import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import { IssueInboxService } from "./IssueInboxService.ts";
import { PullRequestInboxService } from "./PullRequestInboxService.ts";
import { VcsAdapterRouter } from "./VcsAdapterRouter.ts";
import type { VcsProviderAdapter } from "./vcsAdapterTypes.ts";

function makeTempDb() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-issue-inbox-"));
  const db = new KeyCodeDatabase(path.join(dir, "test.sqlite"));
  return {
    dir,
    db,
    cleanup: () => {
      db.sqlite.close();
      fs.rmSync(dir, { recursive: true, force: true });
    },
  };
}

function makeStubAdapter(providerId: "github" | "gitlab" | "forgejo", issueNum: number, title: string): VcsProviderAdapter {
  return {
    providerId,
    listPullRequestsForRepo: async (ctx) => ({
      available: true,
      reason: null,
      repo: { nameWithOwner: ctx.remote.repoPath, defaultBranch: "main", url: `${ctx.remote.webBaseUrl}/${ctx.remote.repoPath}` },
      prs: [
        {
          number: issueNum + 100,
          title: `${providerId} PR`,
          state: "OPEN",
          isDraft: false,
          headRefName: `feat/${providerId}`,
          baseRefName: "main",
          author: "hina",
          url: `${ctx.remote.webBaseUrl}/${ctx.remote.repoPath}/pull/${issueNum + 100}`,
          updatedAt: `2026-12-27T10:0${issueNum}:00.000Z`,
          additions: 10,
          deletions: 2,
          changedFiles: 1,
          reviewDecision: null,
          checks: { pass: 1, fail: 0, pending: 0, state: "success" },
        },
      ],
    }),
    getPullRequestFiles: async () => {
      throw new Error("not used");
    },
    mergePr: async () => ({ ok: true, number: issueNum + 100, method: "squash", message: "ok" }),
    listIssuesForRepo: async (ctx) => ({
      available: true,
      reason: null,
      repo: { nameWithOwner: ctx.remote.repoPath, defaultBranch: "main", url: `${ctx.remote.webBaseUrl}/${ctx.remote.repoPath}` },
      issues: [
        {
          number: issueNum,
          title,
          state: "OPEN",
          author: "hina",
          labels: [providerId],
          assignees: [],
          commentsCount: 1,
          url: `${ctx.remote.webBaseUrl}/${ctx.remote.repoPath}/issues/${issueNum}`,
          updatedAt: `2026-12-27T11:0${issueNum}:00.000Z`,
          createdAt: "2026-12-27T09:00:00.000Z",
          bodyPreview: `${providerId} issue body`,
        },
      ],
    }),
    getIssueDetail: async (ctx, num) => ({
      repo: { nameWithOwner: ctx.remote.repoPath, defaultBranch: "main", url: `${ctx.remote.webBaseUrl}/${ctx.remote.repoPath}` },
      issue: {
        number: num,
        title,
        state: "OPEN",
        author: "hina",
        labels: [providerId],
        assignees: [],
        commentsCount: 1,
        url: `${ctx.remote.webBaseUrl}/${ctx.remote.repoPath}/issues/${num}`,
        updatedAt: `2026-12-27T11:0${issueNum}:00.000Z`,
        createdAt: "2026-12-27T09:00:00.000Z",
        bodyPreview: `${providerId} issue body`,
        body: `Full body for ${providerId} #${num}`,
      },
      comments: [{ id: "c1", author: "bob", body: "Looks good", createdAt: "2026-12-27T10:00:00.000Z" }],
      fetchedAt: "2026-12-27T12:00:00.000Z",
    }),
    postIssueComment: async (_ctx, _num, body) => ({
      ok: true,
      comment: { id: "c2", author: "hina", body, createdAt: "2026-12-27T12:10:00.000Z" },
    }),
  };
}

test("VcsAdapterRouter dispatches GitHub, GitLab, and Forgejo projects across both PR and Issue inboxes", async () => {
  const { dir, db, cleanup } = makeTempDb();
  try {
    const ghDir = path.join(dir, "gh");
    const glDir = path.join(dir, "gl");
    const fjDir = path.join(dir, "fj");
    fs.mkdirSync(ghDir, { recursive: true });
    fs.mkdirSync(glDir, { recursive: true });
    fs.mkdirSync(fjDir, { recursive: true });

    const pGh = db.upsertProject({ name: "gh-app", rootPath: ghDir });
    const pGl = db.upsertProject({ name: "gl-app", rootPath: glDir });
    const pFj = db.upsertProject({ name: "fj-app", rootPath: fjDir });

    const router = new VcsAdapterRouter({
      github: makeStubAdapter("github", 1, "GitHub bug"),
      gitlab: makeStubAdapter("gitlab", 2, "GitLab MR issue"),
      forgejo: makeStubAdapter("forgejo", 3, "Forgejo self-host task"),
      loadSettings: () => ({
        github: { enabled: true, host: null, token: null },
        gitlab: { enabled: true, host: "https://gitlab.example.com", token: "gl-tok" },
        forgejo: { enabled: true, host: "https://codeberg.org", token: "fj-tok" },
      }),
      readRemoteUrl: async (cwd) => {
        if (cwd === ghDir) return "https://github.com/hina/gh-app.git";
        if (cwd === glDir) return "git@gitlab.example.com:team/gl-app.git";
        if (cwd === fjDir) return "https://codeberg.org/hina/fj-app.git";
        return null;
      },
    });

    const issueSvc = new IssueInboxService(db, router);
    const prSvc = new PullRequestInboxService(
      db,
      {
        listPullRequestsForRepo: async () => {
          throw new Error("should use router");
        },
        getPullRequestFiles: async () => {
          throw new Error("should use router");
        },
        mergePr: async () => {
          throw new Error("should use router");
        },
      },
      router,
    );

    const issuesRes = await issueSvc.listInbox({ state: "open" });
    assert.equal(issuesRes.issues.length, 3);
    assert.deepEqual(
      issuesRes.issues.map((i) => i.provider),
      ["forgejo", "gitlab", "github"],
    );
    assert.equal(issuesRes.totalOpen, 3);

    const detail = await issueSvc.getIssueDetail(pGl.id, 2);
    assert.equal(detail.provider, "gitlab");
    assert.equal(detail.issue.body, "Full body for gitlab #2");
    assert.equal(detail.comments.length, 1);

    const posted = await issueSvc.postIssueComment(pFj.id, 3, "Fixed in commit");
    assert.equal(posted.ok, true);
    assert.equal(posted.comment.body, "Fixed in commit");

    const prRes = await prSvc.listInbox({ state: "open" });
    assert.equal(prRes.pulls.length, 3);
    assert.deepEqual(
      prRes.pulls.map((p) => p.provider),
      ["forgejo", "gitlab", "github"],
    );
    assert.equal(pGh.name, "gh-app");
  } finally {
    cleanup();
  }
});
