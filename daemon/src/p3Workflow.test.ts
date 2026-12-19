import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { ActivityService } from "./activity/ActivityService.ts";
import { KeyCodeDatabase } from "./db.ts";
import {
  createWorktree,
  listWorktrees,
  mergeWorktreeBranch,
  removeWorktree,
} from "./git/GitService.ts";
import { GitHubService, type ExecCommandFn } from "./github/GitHubService.ts";

test("P3-1 GitHubService 解析仓库、PR Checks 汇总、CI 列表与失败日志去 ANSI 截断", async () => {
  const calls: Array<{ file: string; args: readonly string[] }> = [];
  const fakeExec: ExecCommandFn = async (file, args) => {
    calls.push({ file, args });
    if (file === "git" && args[0] === "rev-parse") {
      return { stdout: "feat/p3-gh\n", stderr: "" };
    }
    if (file === "gh" && args[0] === "repo") {
      return {
        stdout: JSON.stringify({
          nameWithOwner: "gaoao-3/apsis",
          defaultBranchRef: { name: "main" },
          url: "https://github.com/gaoao-3/apsis",
        }),
        stderr: "",
      };
    }
    if (file === "gh" && args[0] === "pr" && args[1] === "list") {
      return {
        stdout: JSON.stringify([
          {
            number: 42,
            title: "feat: P3-1 GitHub PR & CI",
            state: "OPEN",
            isDraft: false,
            headRefName: "feat/p3-gh",
            baseRefName: "main",
            author: { login: "gaoao-3" },
            url: "https://github.com/gaoao-3/apsis/pull/42",
            updatedAt: "2026-12-07T12:00:00Z",
            additions: 320,
            deletions: 18,
            changedFiles: 6,
            reviewDecision: "REVIEW_REQUIRED",
            statusCheckRollup: [
              { status: "COMPLETED", conclusion: "SUCCESS" },
              { status: "COMPLETED", conclusion: "FAILURE" },
              { status: "IN_PROGRESS", conclusion: "" },
            ],
          },
        ]),
        stderr: "",
      };
    }
    if (file === "gh" && args[0] === "run" && args[1] === "list") {
      return {
        stdout: JSON.stringify([
          {
            databaseId: 998877,
            displayTitle: "feat: P3-1 GitHub PR & CI",
            workflowName: "KeyCode Build & Release",
            headBranch: "feat/p3-gh",
            headSha: "abcdef1234567890",
            status: "completed",
            conclusion: "failure",
            event: "push",
            createdAt: "2026-12-07T11:55:00Z",
            updatedAt: "2026-12-07T11:59:00Z",
            url: "https://github.com/gaoao-3/apsis/actions/runs/998877",
          },
        ]),
        stderr: "",
      };
    }
    if (file === "gh" && args[0] === "run" && args[1] === "view" && args.includes("--json")) {
      return {
        stdout: JSON.stringify({
          databaseId: 998877,
          displayTitle: "feat: P3-1 GitHub PR & CI",
          workflowName: "KeyCode Build & Release",
          headBranch: "feat/p3-gh",
          headSha: "abcdef1234567890",
          conclusion: "failure",
          url: "https://github.com/gaoao-3/apsis/actions/runs/998877",
          jobs: [
            { name: "Daemon Checks", status: "completed", conclusion: "failure" },
            { name: "Plan Release", status: "completed", conclusion: "success" },
          ],
        }),
        stderr: "",
      };
    }
    if (file === "gh" && args[0] === "run" && args[1] === "view" && args.includes("--log-failed")) {
      const lines = Array.from({ length: 240 }, (_, i) => `\u001b[31mERR line ${i + 1}\u001b[0m`);
      return { stdout: lines.join("\n"), stderr: "" };
    }
    throw new Error(`Unexpected command: ${file} ${args.join(" ")}`);
  };

  const svc = new GitHubService(fakeExec);
  const overview = await svc.getOverview("/tmp/repo");
  assert.equal(overview.available, true);
  assert.equal(overview.repo?.nameWithOwner, "gaoao-3/apsis");
  assert.equal(overview.currentBranch, "feat/p3-gh");
  assert.equal(overview.currentBranchPr?.number, 42);
  assert.deepEqual(overview.prs[0]?.checks, {
    pass: 1,
    fail: 1,
    pending: 1,
    state: "failure",
  });
  assert.equal(overview.runs[0]?.headSha, "abcdef123456");

  const log = await svc.getRunFailedLog("/tmp/repo", 998877);
  assert.equal(log.failedJobs.length, 1);
  assert.equal(log.failedJobs[0]?.name, "Daemon Checks");
  assert.equal(log.truncated, true);
  assert.ok(!log.logTail.includes("\u001b["), "ANSI sequences must be stripped");
  assert.ok(log.logTail.includes("ERR line 240"));
  assert.ok(!log.logTail.includes("ERR line 1\n"));
  assert.ok(calls.length >= 5);
});

test("P3-1 GitHubService 创建 PR 自动回填标题、校验非法分支并安全执行合并", async () => {
  const seen: string[][] = [];
  const fakeExec: ExecCommandFn = async (file, args) => {
    seen.push([file, ...args]);
    if (file === "git" && args.includes("--format=%s")) {
      return { stdout: "feat: auto title from latest commit\n", stderr: "" };
    }
    if (file === "git" && args.includes("--oneline")) {
      return { stdout: "abc1234 feat: auto title from latest commit\n", stderr: "" };
    }
    if (file === "gh" && args[0] === "pr" && args[1] === "create") {
      return { stdout: "https://github.com/gaoao-3/apsis/pull/55\n", stderr: "" };
    }
    if (file === "gh" && args[0] === "pr" && args[1] === "merge") {
      return { stdout: "✓ Squashed and merged pull request #55\n", stderr: "" };
    }
    throw new Error(`Unexpected: ${file} ${args.join(" ")}`);
  };

  const svc = new GitHubService(fakeExec);
  await assert.rejects(
    () => svc.createPr("/tmp/repo", { title: "x", base: "--evil" }),
    /非法的目标分支名/,
  );

  const created = await svc.createPr("/tmp/repo", { draft: true, base: "main" });
  assert.equal(created.ok, true);
  assert.equal(created.number, 55);
  assert.equal(created.title, "feat: auto title from latest commit");
  const createCall = seen.find((c) => c[0] === "gh" && c[1] === "pr" && c[2] === "create");
  assert.ok(createCall?.includes("--draft"));
  assert.ok(createCall?.includes("--base"));

  await assert.rejects(() => svc.mergePr("/tmp/repo", -1, "squash"), /非法的 PR 编号/);
  const merged = await svc.mergePr("/tmp/repo", 55, "squash");
  assert.equal(merged.ok, true);
  assert.equal(merged.number, 55);
});

test("P3-2 ActivityService 按紧急度聚合跨会话待审批、巡检告警、运行中、排队与刚完成活动", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-p3-act-"));
  const dbPath = path.join(tmpDir, "test.sqlite");
  const db = new KeyCodeDatabase(dbPath);
  try {
    const project = db.upsertProject({ name: "demo-proj", rootPath: "/tmp/demo-proj" });
    const nowIso = new Date().toISOString();
    const tApproval = db.createThread({
      projectId: project.id,
      title: "待审批会话",
      cwd: project.rootPath,
      engine: "agy",
    });
    db.savePendingRequest({
      id: "req-1",
      threadId: tApproval.id,
      method: "form",
      title: "请选择部署环境",
      message: "staging / prod",
      options: ["staging", "prod"],
      placeholder: null,
      prefill: null,
      createdAt: nowIso,
    });

    const tRunning = db.createThread({
      projectId: project.id,
      title: "后台构建中",
      cwd: project.rootPath,
      engine: "pi",
    });
    db.updateThread(tRunning.id, { status: "running" });
    db.enqueueMessage({ threadId: tRunning.id, text: "跑完单测后发包", mode: "follow_up" });

    const tDone = db.createThread({
      projectId: project.id,
      title: "刚完成的修复",
      cwd: project.rootPath,
      engine: "agy",
    });
    db.appendMessage({
      id: "msg-done-1",
      threadId: tDone.id,
      role: "assistant",
      text: "已完成全部单测并推送",
      thinking: "",
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: nowIso,
    });
    db.updateThread(tDone.id, { latestAssistantPreview: "已完成全部单测并推送" });

    const patrol = db.createScheduledTask({
      name: "每小时健康巡检",
      projectId: project.id,
      cwd: project.rootPath,
      cronExpr: "0 * * * *",
      actionType: "shell",
      payload: "exit 1",
      notifyMode: "on_error",
    });
    db.updateScheduledTask(patrol.id, {
      lastRunAt: nowIso,
      lastStatus: "failed",
      lastSummary: "端口 3888 探测超时",
    });

    const svc = new ActivityService(db);
    const feed = svc.getFeed();

    assert.equal(feed.attentionCount, 2); // 1 approval + 1 patrol_alert
    assert.equal(feed.runningCount, 1);
    assert.equal(feed.queuedCount, 1);
    assert.equal(feed.items[0]?.kind, "approval");
    assert.equal(feed.items[1]?.kind, "patrol_alert");
    assert.ok(feed.items.some((i) => i.kind === "running" && i.threadId === tRunning.id));
    assert.ok(feed.items.some((i) => i.kind === "queued" && i.threadId === tRunning.id));
    assert.ok(feed.items.some((i) => i.kind === "recent_done" && i.threadId === tDone.id));
  } finally {
    db.sqlite.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("P3-4 Git Worktree 管理器支持列出、脏文件统计、合并回主分支、安全边界校验与清理", async () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-p3-wt-"));
  const repoDir = path.join(tmpDir, "repo");
  const wtBaseDir = path.join(tmpDir, "worktrees");
  fs.mkdirSync(repoDir, { recursive: true });
  fs.mkdirSync(wtBaseDir, { recursive: true });
  try {
    const git = (cwd: string, args: string[]) =>
      execFileSync("git", args, {
        cwd,
        env: {
          ...process.env,
          GIT_AUTHOR_NAME: "Test",
          GIT_AUTHOR_EMAIL: "test@example.com",
          GIT_COMMITTER_NAME: "Test",
          GIT_COMMITTER_EMAIL: "test@example.com",
        },
        stdio: "pipe",
      }).toString("utf8");

    git(repoDir, ["init", "-b", "main"]);
    git(repoDir, ["config", "user.name", "Test"]);
    git(repoDir, ["config", "user.email", "test@example.com"]);
    fs.writeFileSync(path.join(repoDir, "README.md"), "hello\n");
    git(repoDir, ["add", "README.md"]);
    git(repoDir, ["commit", "-m", "init"]);

    const created = await createWorktree({
      repoCwd: repoDir,
      worktreesBaseDir: wtBaseDir,
      threadId: "thread-wt-1234",
      branchName: "feat/wt-demo",
    });
    assert.equal(created.ok, true);
    if (!created.ok) return;

    // 在 worktree 中制造未提交改动并验证 dirtyCount
    fs.writeFileSync(path.join(created.worktreePath, "feature.txt"), "new feature\n");
    const listedDirty = await listWorktrees(repoDir);
    assert.equal(listedDirty.isRepo, true);
    assert.equal(listedDirty.worktrees.length, 2);
    const wtEntry = listedDirty.worktrees.find((w) => !w.isMain);
    assert.ok(wtEntry);
    assert.equal(wtEntry.branch, "feat/wt-demo");
    assert.equal(wtEntry.dirtyCount, 1);

    // 提交 worktree 改动后合并回 main
    git(created.worktreePath, ["add", "feature.txt"]);
    git(created.worktreePath, ["commit", "-m", "feat: add feature"]);

    const merged = await mergeWorktreeBranch({
      repoCwd: created.worktreePath,
      sourceBranch: "feat/wt-demo",
      targetBranch: "main",
    });
    assert.equal(merged.ok, true);
    assert.equal(fs.existsSync(path.join(repoDir, "feature.txt")), true);

    // 安全护栏：拒绝删除主工作区或非托管路径
    const badMain = await removeWorktree({
      repoCwd: repoDir,
      worktreePath: repoDir,
      worktreesBaseDir: wtBaseDir,
    });
    assert.equal(badMain.ok, false);

    const badEscape = await removeWorktree({
      repoCwd: repoDir,
      worktreePath: "/tmp",
      worktreesBaseDir: wtBaseDir,
    });
    assert.equal(badEscape.ok, false);

    // 正常移除托管 worktree 并同步删除分支
    const removed = await removeWorktree({
      repoCwd: repoDir,
      worktreePath: created.worktreePath,
      worktreesBaseDir: wtBaseDir,
      deleteBranch: true,
    });
    assert.equal(removed.ok, true);
    if (removed.ok) {
      assert.equal(removed.branchDeleted, true);
    }

    const after = await listWorktrees(repoDir);
    assert.equal(after.worktrees.length, 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("P3-4 SQLite 全历史检索同时支持英文 FTS5 与中文子串（会话 / 消息 / 产物）", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-p3-search-"));
  const db = new KeyCodeDatabase(path.join(tmpDir, "test.sqlite"));
  try {
    const project = db.upsertProject({ name: "apsis-app", rootPath: "/tmp/apsis" });
    const thread = db.createThread({
      projectId: project.id,
      title: "掌机 LCD 上下文卡片重构",
      cwd: project.rootPath,
      engine: "agy",
    });
    const now = new Date().toISOString();
    db.appendMessage({
      id: "m-cn-1",
      threadId: thread.id,
      role: "assistant",
      text: "已完成 RetroPixelStyle 像素硬阴影改造与上下文缓存温热条重构。",
      thinking: "",
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: now,
    });
    db.appendMessage({
      id: "m-en-1",
      threadId: thread.id,
      role: "user",
      text: "Please verify sqlite fts5 tokenizer performance on Android",
      thinking: "",
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: now,
    });
    db.createArtifact({
      title: "P3 路线图对比看板",
      kind: "html",
      content: "<html><body><h1>Worktree Manager & Fulltext</h1></body></html>",
      note: "包含截图圈注与全文检索规划",
      threadId: thread.id,
      workspaceCwd: project.rootPath,
    });

    // 中文搜索：命中消息 + 产物
    const cnRes = db.searchGlobalHistory("像素硬阴影");
    assert.ok(cnRes.hits.some((h) => h.kind === "message" && h.threadId === thread.id));

    const artRes = db.searchGlobalHistory("截图圈注");
    assert.ok(artRes.hits.some((h) => h.kind === "artifact" && h.artifactId));

    // 英文 FTS5 前缀搜索
    const enRes = db.searchGlobalHistory("tokenizer");
    assert.ok(enRes.hits.some((h) => h.kind === "message" && h.snippet.includes("tokenizer")));

    // 会话标题搜索
    const titleRes = db.searchGlobalHistory("上下文卡片");
    assert.ok(titleRes.hits.some((h) => h.kind === "thread" && h.threadId === thread.id));
  } finally {
    db.sqlite.close();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
