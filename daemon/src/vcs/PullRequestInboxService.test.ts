import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import type { GitHubPrFilesResponse, GitHubRepoPullsResult } from "../github/GitHubService.ts";
import { PullRequestInboxService } from "./PullRequestInboxService.ts";

function makeTempDb() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-pr-inbox-"));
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

test("PullRequestInboxService aggregates multi-project PRs, deduplicates repos, and hydrates thread badges", async () => {
  const { dir, db, cleanup } = makeTempDb();
  try {
    const repoA = path.join(dir, "repo-a");
    const repoB = path.join(dir, "repo-b");
    fs.mkdirSync(repoA, { recursive: true });
    fs.mkdirSync(repoB, { recursive: true });
    const projA = db.upsertProject({ name: "alpha", rootPath: repoA });
    const projB = db.upsertProject({ name: "beta", rootPath: repoB });

    const threadA = db.createThread({
      projectId: projA.id,
      title: "Fix P2 inbox",
      cwd: repoA,
      branch: "feat/p2-inbox",
    });

    let listCalls = 0;
    const fakeGithub = {
      listPullRequestsForRepo: async (cwd: string): Promise<GitHubRepoPullsResult> => {
        listCalls += 1;
        if (cwd === repoA) {
          return {
            available: true,
            reason: null,
            repo: { nameWithOwner: "hina/alpha", defaultBranch: "main", url: "https://github.com/hina/alpha" },
            prs: [
              {
                number: 42,
                title: "feat: P2 PR inbox",
                state: "OPEN",
                isDraft: false,
                headRefName: "feat/p2-inbox",
                baseRefName: "main",
                headSha: "sha-pr-42",
                author: "hina",
                labels: ["enhancement"],
                url: "https://github.com/hina/alpha/pull/42",
                updatedAt: "2026-12-27T10:00:00.000Z",
                additions: 120,
                deletions: 14,
                changedFiles: 3,
                reviewDecision: "REVIEW_REQUIRED",
                checks: { pass: 2, fail: 0, pending: 0, state: "success" },
              },
            ],
          };
        }
        return {
          available: true,
          reason: null,
          repo: { nameWithOwner: "hina/beta", defaultBranch: "main", url: "https://github.com/hina/beta" },
          prs: [
            {
              number: 9,
              title: "fix: flaky test",
              state: "OPEN",
              isDraft: true,
              headRefName: "fix/flaky",
              baseRefName: "main",
              headSha: "sha-pr-9",
              author: "hina",
              url: "https://github.com/hina/beta/pull/9",
              updatedAt: "2026-12-27T12:00:00.000Z",
              additions: 8,
              deletions: 2,
              changedFiles: 1,
              reviewDecision: null,
              checks: { pass: 0, fail: 1, pending: 0, state: "failure" },
            },
          ],
        };
      },
      getPullRequestFiles: async (): Promise<GitHubPrFilesResponse> => {
        throw new Error("not used");
      },
      mergePr: async () => ({ ok: true, number: 42, method: "squash" as const, message: "merged" }),
    };

    const service = new PullRequestInboxService(db, fakeGithub);
    const res = await service.listInbox({ state: "open" });

    assert.equal(res.cached, false);
    assert.equal(res.pulls.length, 2);
    // Ordered by updatedAt DESC -> PR #9 first, then PR #42
    assert.equal(res.pulls[0]!.number, 9);
    assert.equal(res.pulls[1]!.number, 42);
    assert.equal(res.pulls[1]!.linkedThreadId, threadA.id);
    assert.equal(res.totalOpen, 2);
    assert.equal(listCalls, 2);

    // Second call uses 60s cache
    const cachedRes = await service.listInbox({ state: "open" });
    assert.equal(cachedRes.cached, true);
    assert.equal(listCalls, 2);

    // Thread hydration attaches #42 badge cleanly without blocking
    const hydrated = service.hydrateThreadSummaries(db.listThreadSummaries(false));
    const hA = hydrated.find((t) => t.id === threadA.id);
    assert.ok(hA?.prBadge);
    assert.equal(hA.prBadge.number, 42);
    assert.equal(hA.prBadge.checksState, "success");
  } finally {
    cleanup();
  }
});

test("PullRequestInboxService tracks per-file viewed state and detects stale head SHA changes", async () => {
  const { dir, db, cleanup } = makeTempDb();
  try {
    const repoA = path.join(dir, "repo-a");
    fs.mkdirSync(repoA, { recursive: true });
    const projA = db.upsertProject({ name: "alpha", rootPath: repoA });

    let currentBlobSha = "blob-v1";
    const fakeGithub = {
      listPullRequestsForRepo: async (): Promise<GitHubRepoPullsResult> => ({
        available: true,
        reason: null,
        repo: { nameWithOwner: "hina/alpha", defaultBranch: "main", url: "https://github.com/hina/alpha" },
        prs: [],
      }),
      getPullRequestFiles: async (): Promise<GitHubPrFilesResponse> => ({
        repo: { nameWithOwner: "hina/alpha", defaultBranch: "main", url: "https://github.com/hina/alpha" },
        pr: {
          number: 7,
          title: "Refactor router",
          body: "Details",
          state: "OPEN",
          isDraft: false,
          headRefName: "refactor/router",
          baseRefName: "main",
          headSha: "head-v1",
          author: "hina",
          url: "https://github.com/hina/alpha/pull/7",
          updatedAt: "2026-12-27T11:00:00.000Z",
          additions: 20,
          deletions: 5,
          changedFiles: 2,
          reviewDecision: null,
          checks: { pass: 1, fail: 0, pending: 0, state: "success" },
        },
        headSha: "head-v1",
        files: [
          {
            path: "src/a.ts",
            previousPath: null,
            status: "modified",
            additions: 10,
            deletions: 2,
            blobSha: currentBlobSha,
            patch: "@@ -1 +1 @@\n-old\n+new",
            truncated: false,
          },
          {
            path: "src/b.ts",
            previousPath: null,
            status: "added",
            additions: 10,
            deletions: 3,
            blobSha: "blob-b",
            patch: "@@ -0,0 +1 @@\n+hello",
            truncated: false,
          },
        ],
        fetchedAt: "2026-12-27T11:05:00.000Z",
      }),
      mergePr: async () => ({ ok: true, number: 7, method: "squash" as const, message: "merged" }),
    };

    const service = new PullRequestInboxService(db, fakeGithub);

    // Mark src/a.ts as viewed at blob-v1
    const markRes = service.setPullRequestFilesViewed(
      "hina/alpha",
      7,
      [{ filePath: "src/a.ts", headSha: "blob-v1" }],
      true,
    );
    assert.equal(markRes.viewedCount, 1);

    const detailV1 = await service.getPullRequestFiles(projA.id, 7);
    assert.equal(detailV1.viewedCount, 1);
    assert.equal(detailV1.files[0]!.viewed, true);
    assert.equal(detailV1.files[0]!.staleSinceViewed, false);
    assert.equal(detailV1.files[1]!.viewed, false);

    // New commit updates blob SHA -> staleSinceViewed flips true
    currentBlobSha = "blob-v2";
    const detailV2 = await service.getPullRequestFiles(projA.id, 7);
    assert.equal(detailV2.files[0]!.viewed, true);
    assert.equal(detailV2.files[0]!.staleSinceViewed, true);
    assert.equal(detailV2.viewedCount, 0);

    // Unmark viewed removes persistence cleanly
    const unmark = service.setPullRequestFilesViewed(
      "hina/alpha",
      7,
      [{ filePath: "src/a.ts", headSha: "blob-v2" }],
      false,
    );
    assert.equal(unmark.viewedCount, 0);
  } finally {
    cleanup();
  }
});
