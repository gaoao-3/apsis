import test from "node:test";
import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { createWorktree, listWorktrees } from "./GitService.ts";
import {
  inferSemanticBranchPrefix,
  loadRepoWorktreeConfig,
  suggestWorktreeBranchName,
} from "./worktreeExtras.ts";

function runGitSync(cwd: string, args: string[]): string {
  return execFileSync("git", args, {
    cwd,
    env: {
      ...process.env,
      LC_ALL: "C",
      GIT_AUTHOR_NAME: "Test",
      GIT_AUTHOR_EMAIL: "test@example.com",
      GIT_COMMITTER_NAME: "Test",
      GIT_COMMITTER_EMAIL: "test@example.com",
    },
    stdio: "pipe",
  })
    .toString("utf8")
    .trim();
}

test("suggestWorktreeBranchName 支持 static / semantic / custom 策略及中文回退", () => {
  assert.equal(
    suggestWorktreeBranchName({
      hint: "Add search bar",
      strategy: "static",
      prefix: "kc",
      suffix: "a1b2",
    }),
    "kc/add-search-bar",
  );
  assert.equal(
    suggestWorktreeBranchName({
      hint: "Add search bar",
      strategy: "static",
      prefix: "kc/",
      suffix: "a1b2",
    }),
    "kc/add-search-bar",
  );
  assert.equal(
    suggestWorktreeBranchName({
      hint: "Add search bar",
      strategy: "static",
      prefix: "",
      suffix: "a1b2",
    }),
    "add-search-bar",
  );

  assert.equal(inferSemanticBranchPrefix("修复登录崩溃问题"), "fix/");
  assert.equal(inferSemanticBranchPrefix("重构 worktree 管理器"), "refactor/");
  assert.equal(inferSemanticBranchPrefix("Add dark theme"), "feat/");

  assert.equal(
    suggestWorktreeBranchName({
      hint: "fix crash on login",
      strategy: "semantic",
      prefix: "kc",
      suffix: "c3d4",
    }),
    "fix/fix-crash-on-login",
  );
  assert.equal(
    suggestWorktreeBranchName({
      hint: "重构 worktree",
      strategy: "semantic",
      prefix: "kc",
      suffix: "e5f6",
    }),
    "refactor/worktree",
  );
  assert.equal(
    suggestWorktreeBranchName({
      hint: "修复登录崩溃",
      strategy: "semantic",
      prefix: "kc",
      suffix: "99aa",
    }),
    "fix/wt-99aa",
  );
  assert.equal(
    suggestWorktreeBranchName({
      hint: "Custom task flow",
      strategy: "custom",
      prefix: "kc",
      suffix: "1234",
    }),
    "custom-task-flow",
  );
});

test("loadRepoWorktreeConfig 解析 apsis.json 并在畸形 JSON 时安全回退", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wt-cfg-"));
  try {
    assert.deepEqual(loadRepoWorktreeConfig(tmpDir).setupCommands, []);

    fs.writeFileSync(
      path.join(tmpDir, "apsis.json"),
      JSON.stringify({
        worktree: {
          submodules: "top-level",
          setupScript: ["npm ci", "npm run codegen"],
          baseRef: "develop",
          startFromOrigin: false,
        },
      }),
    );
    const parsed = loadRepoWorktreeConfig(tmpDir);
    assert.equal(parsed.submodules, "top-level");
    assert.deepEqual(parsed.setupCommands, ["npm ci", "npm run codegen"]);
    assert.equal(parsed.baseRef, "develop");
    assert.equal(parsed.startFromOrigin, false);

    fs.writeFileSync(path.join(tmpDir, "apsis.json"), "{ invalid-json");
    const broken = loadRepoWorktreeConfig(tmpDir);
    assert.deepEqual(broken.setupCommands, []);
    assert.equal(broken.submodules, null);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("createWorktree 开启 startFromOrigin 时拉取远端最新提交并以此创建分支", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wt-origin-"));
  const bareDir = path.join(tmpDir, "origin.git");
  const upstreamClone = path.join(tmpDir, "upstream-work");
  const localDir = path.join(tmpDir, "local");
  const wtBaseDir = path.join(tmpDir, "worktrees");
  fs.mkdirSync(bareDir, { recursive: true });
  fs.mkdirSync(wtBaseDir, { recursive: true });
  try {
    runGitSync(bareDir, ["init", "--bare", "-b", "main"]);
    runGitSync(tmpDir, ["clone", bareDir, localDir]);
    runGitSync(localDir, ["config", "user.name", "Test"]);
    runGitSync(localDir, ["config", "user.email", "test@example.com"]);
    fs.writeFileSync(path.join(localDir, "base.txt"), "v1\n");
    runGitSync(localDir, ["add", "base.txt"]);
    runGitSync(localDir, ["commit", "-m", "v1"]);
    runGitSync(localDir, ["push", "-u", "origin", "main"]);

    // 另一端推送新提交到 origin/main，使本地 main 落后一个提交
    runGitSync(tmpDir, ["clone", bareDir, upstreamClone]);
    runGitSync(upstreamClone, ["config", "user.name", "Test"]);
    runGitSync(upstreamClone, ["config", "user.email", "test@example.com"]);
    fs.writeFileSync(path.join(upstreamClone, "remote-new.txt"), "from-origin\n");
    runGitSync(upstreamClone, ["add", "remote-new.txt"]);
    runGitSync(upstreamClone, ["commit", "-m", "remote commit"]);
    runGitSync(upstreamClone, ["push", "origin", "main"]);
    const remoteHead = runGitSync(upstreamClone, ["rev-parse", "HEAD"]);

    const created = await createWorktree({
      repoCwd: localDir,
      worktreesBaseDir: wtBaseDir,
      threadId: "thread-origin-1",
      branchHint: "Sync origin feature",
      branchNamingStrategy: "static",
      branchPrefix: "kc",
      startFromOrigin: true,
    });
    assert.equal(created.ok, true);
    if (!created.ok) return;

    assert.equal(created.meta.startedFromOrigin, true);
    assert.equal(created.meta.resolvedBaseRef, "origin/main");
    const wtHead = runGitSync(created.worktreePath, ["rev-parse", "HEAD"]);
    assert.equal(wtHead, remoteHead);
    assert.equal(fs.existsSync(path.join(created.worktreePath, "remote-new.txt")), true);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("createWorktree 自动运行 apsis.json setupScript 并容忍脚本失败而不阻断建树", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wt-setup-"));
  const repoDir = path.join(tmpDir, "repo");
  const wtBaseDir = path.join(tmpDir, "worktrees");
  fs.mkdirSync(repoDir, { recursive: true });
  fs.mkdirSync(wtBaseDir, { recursive: true });
  try {
    runGitSync(repoDir, ["init", "-b", "main"]);
    runGitSync(repoDir, ["config", "user.name", "Test"]);
    runGitSync(repoDir, ["config", "user.email", "test@example.com"]);
    fs.writeFileSync(
      path.join(repoDir, "apsis.json"),
      JSON.stringify({
        worktree: {
          setupScript:
            'node -e "require(\'fs\').writeFileSync(\'setup-ok.txt\', String(process.env.APSIS_WORKTREE_BRANCH) + \'|\' + String(process.env.APSIS_WORKTREE_PATH))"',
        },
      }),
    );
    runGitSync(repoDir, ["add", "apsis.json"]);
    runGitSync(repoDir, ["commit", "-m", "add apsis config"]);

    const okRes = await createWorktree({
      repoCwd: repoDir,
      worktreesBaseDir: wtBaseDir,
      threadId: "thread-setup-1",
      branchName: "kc/setup-pass",
    });
    assert.equal(okRes.ok, true);
    if (!okRes.ok) return;
    assert.equal(okRes.meta.setupScript?.ran, true);
    assert.equal(okRes.meta.setupScript?.ok, true);
    const outFile = path.join(okRes.worktreePath, "setup-ok.txt");
    assert.equal(fs.existsSync(outFile), true);
    const content = fs.readFileSync(outFile, "utf8");
    assert.ok(content.includes("kc/setup-pass|"));

    // 失败脚本不应阻止 Worktree 创建成功，而是通过 meta.setupScript.ok=false 反馈
    fs.writeFileSync(
      path.join(repoDir, "apsis.json"),
      JSON.stringify({ worktree: { setupScript: "exit 2" } }),
    );
    runGitSync(repoDir, ["add", "apsis.json"]);
    runGitSync(repoDir, ["commit", "-m", "failing setup"]);

    const failRes = await createWorktree({
      repoCwd: repoDir,
      worktreesBaseDir: wtBaseDir,
      threadId: "thread-setup-2",
      branchName: "kc/setup-fail",
    });
    assert.equal(failRes.ok, true);
    if (!failRes.ok) return;
    assert.equal(failRes.meta.setupScript?.ran, true);
    assert.equal(failRes.meta.setupScript?.ok, false);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("createWorktree carryUncommittedChanges 支持原子转移暂存/工作区/未跟踪改动，并在冲突时完整回滚", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wt-handoff-"));
  const repoDir = path.join(tmpDir, "repo");
  const wtBaseDir = path.join(tmpDir, "worktrees");
  fs.mkdirSync(repoDir, { recursive: true });
  fs.mkdirSync(wtBaseDir, { recursive: true });
  try {
    runGitSync(repoDir, ["init", "-b", "main"]);
    runGitSync(repoDir, ["config", "user.name", "Test"]);
    runGitSync(repoDir, ["config", "user.email", "test@example.com"]);
    fs.writeFileSync(path.join(repoDir, "tracked.txt"), "base\n");
    fs.writeFileSync(path.join(repoDir, "staged.txt"), "init\n");
    runGitSync(repoDir, ["add", "tracked.txt", "staged.txt"]);
    runGitSync(repoDir, ["commit", "-m", "init"]);

    // 创建另一分支用于制造后续冲突场景
    runGitSync(repoDir, ["checkout", "-b", "other"]);
    fs.writeFileSync(path.join(repoDir, "tracked.txt"), "other-branch-change\n");
    runGitSync(repoDir, ["add", "tracked.txt"]);
    runGitSync(repoDir, ["commit", "-m", "other change"]);
    runGitSync(repoDir, ["checkout", "main"]);

    // 制造：1. 已暂存改动 2. 未暂存改动 3. 未跟踪新文件
    fs.writeFileSync(path.join(repoDir, "staged.txt"), "staged-new\n");
    runGitSync(repoDir, ["add", "staged.txt"]);
    fs.writeFileSync(path.join(repoDir, "tracked.txt"), "unstaged-new\n");
    fs.writeFileSync(path.join(repoDir, "untracked.txt"), "brand-new\n");

    const handoff = await createWorktree({
      repoCwd: repoDir,
      worktreesBaseDir: wtBaseDir,
      threadId: "thread-handoff-1",
      branchName: "kc/handoff-ok",
      carryUncommittedChanges: true,
    });
    assert.equal(handoff.ok, true);
    if (!handoff.ok) return;

    assert.equal(handoff.meta.transferredChanges, true);
    const norm = (s: string) => s.replace(/\r\n/g, "\n");
    assert.equal(norm(fs.readFileSync(path.join(handoff.worktreePath, "staged.txt"), "utf8")), "staged-new\n");
    assert.equal(norm(fs.readFileSync(path.join(handoff.worktreePath, "tracked.txt"), "utf8")), "unstaged-new\n");
    assert.equal(norm(fs.readFileSync(path.join(handoff.worktreePath, "untracked.txt"), "utf8")), "brand-new\n");
    assert.equal(runGitSync(repoDir, ["status", "--porcelain"]), "");
    assert.equal(runGitSync(repoDir, ["stash", "list"]), "");

    // 在 main 上制造与 other 分支冲突的改动，以 other 为基准尝试 handoff 应失败并保留原工作区改动
    fs.writeFileSync(path.join(repoDir, "tracked.txt"), "conflicting-local-edit\n");
    const conflictRes = await createWorktree({
      repoCwd: repoDir,
      worktreesBaseDir: wtBaseDir,
      threadId: "thread-handoff-2",
      branchName: "kc/handoff-conflict",
      baseRef: "other",
      carryUncommittedChanges: true,
    });
    assert.equal(conflictRes.ok, false);
    assert.equal(
      norm(fs.readFileSync(path.join(repoDir, "tracked.txt"), "utf8")),
      "conflicting-local-edit\n",
    );
    const listed = await listWorktrees(repoDir);
    assert.equal(
      listed.worktrees.some((w) => w.branch === "kc/handoff-conflict"),
      false,
    );
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
