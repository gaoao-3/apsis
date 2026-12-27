import assert from "node:assert/strict";
import test from "node:test";
import { ForgejoVcsAdapter } from "./ForgejoVcsAdapter.ts";
import { GitLabVcsAdapter } from "./GitLabVcsAdapter.ts";
import { parseGitRemoteUrl } from "./remoteUrlParser.ts";

function jsonResponse(payload: unknown, status = 200): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

test("GitLabVcsAdapter maps merge requests, file diffs, issues, and comments over REST v4", async () => {
  const calls: Array<{ url: string; method: string; token: string | null }> = [];
  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = init?.method ?? "GET";
    const headers = init?.headers as Record<string, string> | undefined;
    calls.push({ url, method, token: headers?.["PRIVATE-TOKEN"] ?? null });

    if (url.includes("/merge_requests/12/changes")) {
      return jsonResponse({
        iid: 12,
        title: "feat: gitlab adapter",
        description: "MR description",
        state: "opened",
        draft: false,
        source_branch: "feat/gl",
        target_branch: "main",
        sha: "sha-gl-12",
        author: { username: "hina" },
        web_url: "https://gitlab.example.com/group/sub/app/-/merge_requests/12",
        updated_at: "2026-12-27T10:00:00Z",
        changes: [
          {
            new_path: "src/app.ts",
            old_path: "src/app.ts",
            new_file: false,
            deleted_file: false,
            renamed_file: false,
            diff: "@@ -1 +1,2 @@\n-old\n+new\n+line2",
          },
        ],
      });
    }
    if (url.includes("/merge_requests?")) {
      return jsonResponse([
        {
          iid: 12,
          title: "feat: gitlab adapter",
          state: "opened",
          draft: false,
          source_branch: "feat/gl",
          target_branch: "main",
          sha: "sha-gl-12",
          author: { username: "hina" },
          labels: ["backend"],
          web_url: "https://gitlab.example.com/group/sub/app/-/merge_requests/12",
          updated_at: "2026-12-27T10:00:00Z",
          head_pipeline: { status: "success" },
        },
      ]);
    }
    if (url.includes("/issues/5/notes") && method === "POST") {
      return jsonResponse({ id: 99, body: "LGTM", author: { username: "hina" }, created_at: "2026-12-27T11:00:00Z" });
    }
    if (url.includes("/issues/5/notes")) {
      return jsonResponse([
        { id: 1, system: true, body: "changed title", author: { username: "bot" }, created_at: "2026-12-27T09:00:00Z" },
        { id: 2, system: false, body: "Reproduced on Android", author: { username: "alice" }, created_at: "2026-12-27T09:30:00Z" },
      ]);
    }
    if (url.includes("/issues/5")) {
      return jsonResponse({
        iid: 5,
        title: "Bug in dark mode",
        description: "Detailed steps",
        state: "opened",
        author: { username: "alice" },
        labels: ["bug"],
        user_notes_count: 1,
        web_url: "https://gitlab.example.com/group/sub/app/-/issues/5",
        updated_at: "2026-12-27T09:30:00Z",
        created_at: "2026-12-27T08:00:00Z",
      });
    }
    if (url.includes("/issues?")) {
      return jsonResponse([
        {
          iid: 5,
          title: "Bug in dark mode",
          description: "Detailed steps",
          state: "opened",
          author: { username: "alice" },
          labels: ["bug"],
          user_notes_count: 1,
          web_url: "https://gitlab.example.com/group/sub/app/-/issues/5",
          updated_at: "2026-12-27T09:30:00Z",
          created_at: "2026-12-27T08:00:00Z",
        },
      ]);
    }
    throw new Error(`Unexpected URL: ${url}`);
  };

  const adapter = new GitLabVcsAdapter({
    resolveToken: () => "glpat-secret",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: mockFetch,
  });
  const ctx = { cwd: "/tmp/app", remote: parseGitRemoteUrl("git@gitlab.example.com:group/sub/app.git")! };

  const pulls = await adapter.listPullRequestsForRepo(ctx, "open");
  assert.equal(pulls.available, true);
  assert.equal(pulls.prs.length, 1);
  assert.equal(pulls.prs[0]!.number, 12);
  assert.equal(pulls.prs[0]!.checks.state, "success");
  assert.equal(calls[0]!.token, "glpat-secret");

  const files = await adapter.getPullRequestFiles(ctx, 12);
  assert.equal(files.files.length, 1);
  assert.equal(files.files[0]!.additions, 2);
  assert.equal(files.files[0]!.deletions, 1);

  const issues = await adapter.listIssuesForRepo(ctx, "open");
  assert.equal(issues.issues.length, 1);
  assert.equal(issues.issues[0]!.number, 5);

  const detail = await adapter.getIssueDetail(ctx, 5);
  assert.equal(detail.comments.length, 1); // system note filtered out
  assert.equal(detail.comments[0]!.author, "alice");

  const posted = await adapter.postIssueComment(ctx, 5, "LGTM");
  assert.equal(posted.ok, true);
  assert.equal(posted.comment.body, "LGTM");
});

test("ForgejoVcsAdapter maps PRs, Issues (excluding PRs), and comments over REST v1", async () => {
  const mockFetch: typeof fetch = async (input, init) => {
    const url = String(input);
    const method = init?.method ?? "GET";
    const headers = init?.headers as Record<string, string> | undefined;
    assert.equal(headers?.Authorization, "token fj-secret");

    if (url.includes("/pulls?")) {
      return jsonResponse([
        {
          number: 3,
          title: "chore: forgejo support",
          state: "open",
          draft: true,
          merged: false,
          head: { ref: "chore/fj", sha: "sha-fj-3" },
          base: { ref: "main" },
          user: { login: "hina" },
          labels: [{ name: "ci" }],
          html_url: "https://codeberg.org/hina/demo/pulls/3",
          updated_at: "2026-12-27T12:00:00Z",
          additions: 15,
          deletions: 4,
          changed_files: 2,
        },
      ]);
    }
    if (url.includes("/issues?type=issues")) {
      return jsonResponse([
        {
          number: 8,
          title: "Support self-hosted Gitea",
          body: "Needs token auth",
          state: "open",
          user: { login: "hina" },
          labels: [{ name: "feature" }],
          comments: 2,
          html_url: "https://codeberg.org/hina/demo/issues/8",
          updated_at: "2026-12-27T12:10:00Z",
          created_at: "2026-12-27T11:00:00Z",
        },
        {
          number: 3,
          title: "PR disguised as issue",
          pull_request: { merged: false },
          state: "open",
        },
      ]);
    }
    if (url.includes("/issues/8/comments") && method === "POST") {
      return jsonResponse({ id: 501, body: "On it!", user: { login: "hina" }, created_at: "2026-12-27T12:20:00Z" });
    }
    throw new Error(`Unexpected URL: ${url}`);
  };

  const adapter = new ForgejoVcsAdapter({
    resolveToken: () => "fj-secret",
    resolveHost: () => "https://codeberg.org",
    fetchFn: mockFetch,
  });
  const ctx = { cwd: "/tmp/demo", remote: parseGitRemoteUrl("https://codeberg.org/hina/demo.git")! };

  const pulls = await adapter.listPullRequestsForRepo(ctx, "open");
  assert.equal(pulls.available, true);
  assert.equal(pulls.prs[0]!.isDraft, true);
  assert.equal(pulls.prs[0]!.headSha, "sha-fj-3");

  const issues = await adapter.listIssuesForRepo(ctx, "open");
  assert.equal(issues.issues.length, 1); // PR filtered out
  assert.equal(issues.issues[0]!.number, 8);

  const posted = await adapter.postIssueComment(ctx, 8, "On it!");
  assert.equal(posted.ok, true);
  assert.equal(posted.comment.body, "On it!");
});
