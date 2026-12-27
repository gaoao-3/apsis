import assert from "node:assert/strict";
import test from "node:test";
import { GitHubService } from "../github/GitHubService.ts";
import { ForgejoVcsAdapter } from "./ForgejoVcsAdapter.ts";
import { GitLabVcsAdapter, type VcsFetchFn } from "./GitLabVcsAdapter.ts";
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

test("GitLab and Forgejo adapters support getOverview (pipelines/statuses) and createPr", async () => {
  const glFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/merge_requests?state=opened&order_by=updated_at&sort=desc&per_page=15")) {
      return jsonResponse([
        {
          iid: 19,
          title: "feat: mobile inbox",
          state: "opened",
          source_branch: "feat/inbox",
          target_branch: "main",
          author: { username: "hina" },
          web_url: "https://gitlab.example.com/team/app/-/merge_requests/19",
          updated_at: "2026-12-27T13:00:00Z",
        },
      ]);
    }
    if (url.includes("/pipelines?per_page=10")) {
      return jsonResponse([
        { id: 901, status: "success", ref: "feat/inbox", sha: "abcdef1234567890", source: "push", web_url: "https://gitlab.example.com/p/901" },
      ]);
    }
    if (url.endsWith("/merge_requests") && method === "POST") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      assert.equal(payload.source_branch, "feat/inbox");
      assert.equal(payload.title, "Draft: New MR");
      return jsonResponse({ iid: 20, title: payload.title, web_url: "https://gitlab.example.com/team/app/-/merge_requests/20" });
    }
    throw new Error(`Unexpected GL URL: ${url}`);
  };

  const gl = new GitLabVcsAdapter({
    resolveToken: () => "gl-tok",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: glFetch,
    readCurrentBranch: async () => "feat/inbox",
  });
  const glCtx = { cwd: "/tmp/gl", remote: parseGitRemoteUrl("https://gitlab.example.com/team/app.git")! };
  const glOv = await gl.getOverview(glCtx);
  assert.equal(glOv.provider, "gitlab");
  assert.equal(glOv.available, true);
  assert.equal(glOv.currentBranchPr?.number, 19);
  assert.equal(glOv.runs.length, 1);
  assert.equal(glOv.runs[0]!.conclusion, "success");

  const glCreated = await gl.createPr(glCtx, { title: "New MR", body: "desc", base: "main", draft: true });
  assert.equal(glCreated.ok, true);
  assert.equal(glCreated.number, 20);

  const fjFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.includes("/pulls?") && method === "GET") {
      return jsonResponse([]);
    }
    if (url.includes("/statuses?limit=10")) {
      return jsonResponse([{ id: 7, status: "success", context: "ci/build", description: "All checks passed", target_url: "https://codeberg.org/ci/7" }]);
    }
    if (url.endsWith("/pulls") && method === "POST") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      assert.equal(payload.head, "fix/auth");
      return jsonResponse({ number: 11, title: payload.title, html_url: "https://codeberg.org/hina/demo/pulls/11" });
    }
    throw new Error(`Unexpected FJ URL: ${url}`);
  };
  const fj = new ForgejoVcsAdapter({
    resolveToken: () => "fj-tok",
    resolveHost: () => "https://codeberg.org",
    fetchFn: fjFetch,
    readCurrentBranch: async () => "fix/auth",
  });
  const fjCtx = { cwd: "/tmp/fj", remote: parseGitRemoteUrl("https://codeberg.org/hina/demo.git")! };
  const fjOv = await fj.getOverview(fjCtx);
  assert.equal(fjOv.provider, "forgejo");
  assert.equal(fjOv.runs.length, 1);
  assert.equal(fjOv.runs[0]!.workflowName, "ci/build");

  const fjCreated = await fj.createPr(fjCtx, { title: "Fix auth", body: "done", base: "main" });
  assert.equal(fjCreated.ok, true);
  assert.equal(fjCreated.number, 11);
});

test("GitLab postPrComment and getRunFailedLog fetch MR notes and strip ANSI from failed job trace", async () => {
  const glFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/merge_requests/19/notes") && method === "POST") {
      return jsonResponse({ id: 701, body: "LGTM with 1 nit", author: { username: "hina" }, created_at: "2026-12-27T14:00:00Z" });
    }
    if (url.endsWith("/pipelines/901")) {
      return jsonResponse({ id: 901, ref: "feat/inbox", sha: "deadbeef123456", status: "failed", web_url: "https://gitlab.example.com/p/901" });
    }
    if (url.includes("/pipelines/901/jobs?scope[]=failed")) {
      return jsonResponse([{ id: 8801, name: "unit-tests", status: "failed", failure_reason: "script_failure" }]);
    }
    if (url.endsWith("/jobs/8801/trace")) {
      return new Response("\x1b[31mFAIL\x1b[0m src/auth.test.ts\nAssertionError: 401", { status: 200 });
    }
    throw new Error(`Unexpected GL P5 URL: ${url}`);
  };
  const gl = new GitLabVcsAdapter({
    resolveToken: () => "gl-tok",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: glFetch,
  });
  const ctx = { cwd: "/tmp/gl", remote: parseGitRemoteUrl("https://gitlab.example.com/team/app.git")! };

  const comment = await gl.postPrComment(ctx, 19, "LGTM with 1 nit");
  assert.equal(comment.ok, true);
  assert.equal(comment.comment.body, "LGTM with 1 nit");

  const log = await gl.getRunFailedLog(ctx, 901);
  assert.equal(log.runId, 901);
  assert.equal(log.failedJobs[0]!.name, "unit-tests");
  assert.ok(log.logTail.includes("FAIL src/auth.test.ts"));
  assert.ok(!log.logTail.includes("\x1b["), "ANSI codes should be stripped");
});

test("GitLab and Forgejo adapters support createIssue", async () => {
  const glFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/issues") && method === "POST") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      assert.equal(payload.title, "Fix dark mode contrast");
      assert.equal(payload.labels, "ui,bug");
      return jsonResponse({
        iid: 42,
        title: payload.title,
        description: payload.description,
        state: "opened",
        labels: ["ui", "bug"],
        author: { username: "hina" },
        web_url: "https://gitlab.example.com/team/app/-/issues/42",
        created_at: "2026-12-27T15:00:00Z",
      });
    }
    throw new Error(`Unexpected GL createIssue URL: ${url}`);
  };
  const gl = new GitLabVcsAdapter({
    resolveToken: () => "gl-tok",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: glFetch,
  });
  const glCtx = { cwd: "/tmp/gl", remote: parseGitRemoteUrl("https://gitlab.example.com/team/app.git")! };
  const glCreated = await gl.createIssue(glCtx, {
    title: "Fix dark mode contrast",
    body: "Sidebar pill text is dim",
    labels: ["ui", "bug"],
  });
  assert.equal(glCreated.ok, true);
  assert.equal(glCreated.issue.number, 42);
  assert.deepEqual(glCreated.issue.labels, ["ui", "bug"]);

  const fjFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/repos/hina/demo/issues") && method === "POST") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      assert.equal(payload.title, "Support Forgejo tags");
      return jsonResponse({
        number: 15,
        title: payload.title,
        body: payload.body,
        state: "open",
        user: { login: "hina" },
        html_url: "https://codeberg.org/hina/demo/issues/15",
        created_at: "2026-12-27T15:05:00Z",
      });
    }
    throw new Error(`Unexpected FJ createIssue URL: ${url}`);
  };
  const fj = new ForgejoVcsAdapter({
    resolveToken: () => "fj-tok",
    resolveHost: () => "https://codeberg.org",
    fetchFn: fjFetch,
  });
  const fjCtx = { cwd: "/tmp/fj", remote: parseGitRemoteUrl("https://codeberg.org/hina/demo.git")! };
  const fjCreated = await fj.createIssue(fjCtx, {
    title: "Support Forgejo tags",
    body: "List tags in git history",
  });
  assert.equal(fjCreated.ok, true);
  assert.equal(fjCreated.issue.number, 15);
  assert.equal(fjCreated.issue.url, "https://codeberg.org/hina/demo/issues/15");
});

test("GitLab and Forgejo adapters support submitPrReview and updateIssueState", async () => {
  const glCalls: string[] = [];
  const glFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    glCalls.push(`${method} ${url}`);
    if (url.endsWith("/merge_requests/19/approve") && method === "POST") {
      return jsonResponse({ approved: true });
    }
    if (url.endsWith("/merge_requests/19/notes") && method === "POST") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      return jsonResponse({ id: 901, body: payload.body, author: { username: "hina" }, created_at: "2026-12-27T15:35:00Z" });
    }
    if (url.endsWith("/issues/42") && method === "PUT") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      return jsonResponse({ iid: 42, state: payload.state_event === "close" ? "closed" : "opened" });
    }
    throw new Error(`Unexpected GL P8 URL: ${method} ${url}`);
  };
  const gl = new GitLabVcsAdapter({
    resolveToken: () => "gl-tok",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: glFetch,
  });
  const glCtx = { cwd: "/tmp/gl", remote: parseGitRemoteUrl("https://gitlab.example.com/team/app.git")! };

  const glApproved = await gl.submitPrReview(glCtx, 19, "approve", "Ship it!");
  assert.equal(glApproved.ok, true);
  assert.equal(glApproved.event, "approve");
  assert.equal(glCalls.length, 2);

  const glClosed = await gl.updateIssueState(glCtx, 42, "closed");
  assert.equal(glClosed.ok, true);
  assert.equal(glClosed.state, "CLOSED");

  const glReopened = await gl.updateIssueState(glCtx, 42, "open");
  assert.equal(glReopened.state, "OPEN");

  const fjFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/repos/hina/demo/pulls/11/reviews") && method === "POST") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      assert.equal(payload.event, "REQUEST_CHANGES");
      assert.equal(payload.body, "Please add unit tests");
      return jsonResponse({ id: 55, state: "REQUEST_CHANGES" });
    }
    if (url.endsWith("/repos/hina/demo/issues/15") && method === "PATCH") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as Record<string, unknown>;
      return jsonResponse({ number: 15, state: payload.state });
    }
    throw new Error(`Unexpected FJ P8 URL: ${method} ${url}`);
  };
  const fj = new ForgejoVcsAdapter({
    resolveToken: () => "fj-tok",
    resolveHost: () => "https://codeberg.org",
    fetchFn: fjFetch,
  });
  const fjCtx = { cwd: "/tmp/fj", remote: parseGitRemoteUrl("https://codeberg.org/hina/demo.git")! };

  const fjReq = await fj.submitPrReview(fjCtx, 11, "request_changes", "Please add unit tests");
  assert.equal(fjReq.ok, true);
  assert.equal(fjReq.event, "request_changes");

  const fjClosed = await fj.updateIssueState(fjCtx, 15, "closed");
  assert.equal(fjClosed.state, "CLOSED");
});

test("GitLab and Forgejo getPullRequestFiles include PR discussion comments filtering system notes", async () => {
  const glFetch: VcsFetchFn = async (input) => {
    const url = String(input);
    if (url.endsWith("/merge_requests/19/changes")) {
      return jsonResponse({
        iid: 19,
        title: "feat: discussion",
        description: "MR description body",
        state: "opened",
        source_branch: "feat/d",
        target_branch: "main",
        sha: "abc123",
        author: { username: "hina" },
        changes: [{ new_path: "a.ts", diff: "@@ -1 +1 @@\n-old\n+new\n" }],
      });
    }
    if (url.includes("/merge_requests/19/notes")) {
      return jsonResponse([
        { id: 1, system: true, body: "added 1 commit", author: { username: "bot" }, created_at: "2026-12-27T10:00:00Z" },
        { id: 2, system: false, body: "Looks clean!", author: { username: "alice" }, created_at: "2026-12-27T11:00:00Z" },
      ]);
    }
    throw new Error(`Unexpected GL P9 URL: ${url}`);
  };
  const gl = new GitLabVcsAdapter({
    resolveToken: () => "gl-tok",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: glFetch,
  });
  const glCtx = { cwd: "/tmp/gl", remote: parseGitRemoteUrl("https://gitlab.example.com/team/app.git")! };
  const glDetail = await gl.getPullRequestFiles(glCtx, 19);
  assert.equal(glDetail.comments?.length, 1);
  assert.equal(glDetail.comments?.[0]?.author, "alice");
  assert.equal(glDetail.comments?.[0]?.body, "Looks clean!");

  const fjFetch: VcsFetchFn = async (input) => {
    const url = String(input);
    if (url.endsWith("/pulls/11")) {
      return jsonResponse({
        number: 11,
        title: "feat: fj discussion",
        body: "PR body",
        state: "open",
        head: { ref: "feat/x", sha: "def456" },
        base: { ref: "main" },
        user: { login: "hina" },
      });
    }
    if (url.includes("/pulls/11/files")) {
      return jsonResponse([{ filename: "b.ts", status: "modified", additions: 1, deletions: 0, patch: "@@ -1 +1 @@\n+x" }]);
    }
    if (url.includes("/issues/11/comments")) {
      return jsonResponse([
        { id: 9, body: "Nice patch", user: { login: "bob" }, created_at: "2026-12-27T12:00:00Z", html_url: "https://codeberg.org/c/9" },
      ]);
    }
    throw new Error(`Unexpected FJ P9 URL: ${url}`);
  };
  const fj = new ForgejoVcsAdapter({
    resolveToken: () => "fj-tok",
    resolveHost: () => "https://codeberg.org",
    fetchFn: fjFetch,
  });
  const fjCtx = { cwd: "/tmp/fj", remote: parseGitRemoteUrl("https://codeberg.org/hina/demo.git")! };
  const fjDetail = await fj.getPullRequestFiles(fjCtx, 11);
  assert.equal(fjDetail.comments?.length, 1);
  assert.equal(fjDetail.comments?.[0]?.author, "bob");
});

test("Wave P12-1: GitLab and Forgejo setPrDraft toggle Draft/WIP title prefix and rerunRun retries pipeline", async () => {
  let glTitle = "feat: add mobile telemetry";
  let glRetriedPipelineId: number | null = null;
  const glFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/merge_requests/42") && method === "GET") {
      return jsonResponse({ iid: 42, title: glTitle, draft: /^draft:/i.test(glTitle) });
    }
    if (url.endsWith("/merge_requests/42") && method === "PUT") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as { title?: string };
      glTitle = String(payload.title ?? glTitle);
      return jsonResponse({ iid: 42, title: glTitle, draft: /^draft:/i.test(glTitle) });
    }
    if (url.endsWith("/pipelines/707/retry") && method === "POST") {
      glRetriedPipelineId = 707;
      return jsonResponse({ id: 707, status: "running" });
    }
    throw new Error(`Unexpected GL P12 URL: ${method} ${url}`);
  };
  const gl = new GitLabVcsAdapter({
    resolveToken: () => "gl-tok",
    resolveHost: () => "https://gitlab.example.com",
    fetchFn: glFetch,
  });
  const glCtx = { cwd: "/tmp/gl", remote: parseGitRemoteUrl("https://gitlab.example.com/team/app.git")! };

  const glDraftOn = await gl.setPrDraft(glCtx, 42, true);
  assert.equal(glDraftOn.ok, true);
  assert.equal(glDraftOn.isDraft, true);
  assert.equal(glTitle, "Draft: feat: add mobile telemetry");

  const glDraftOff = await gl.setPrDraft(glCtx, 42, false);
  assert.equal(glDraftOff.ok, true);
  assert.equal(glDraftOff.isDraft, false);
  assert.equal(glTitle, "feat: add mobile telemetry");

  const glRetry = await gl.rerunRun(glCtx, 707);
  assert.equal(glRetry.ok, true);
  assert.equal(glRetry.runId, 707);
  assert.equal(glRetriedPipelineId, 707);

  let fjTitle = "WIP: fix dark mode borders";
  const fjFetch: VcsFetchFn = async (input, init) => {
    const url = String(input);
    const method = (init?.method ?? "GET").toUpperCase();
    if (url.endsWith("/pulls/8") && method === "GET") {
      return jsonResponse({ number: 8, title: fjTitle });
    }
    if (url.endsWith("/pulls/8") && method === "PATCH") {
      const payload = JSON.parse(String(init?.body ?? "{}")) as { title?: string };
      fjTitle = String(payload.title ?? fjTitle);
      return jsonResponse({ number: 8, title: fjTitle });
    }
    throw new Error(`Unexpected FJ P12 URL: ${method} ${url}`);
  };
  const fj = new ForgejoVcsAdapter({
    resolveToken: () => "fj-tok",
    resolveHost: () => "https://codeberg.org",
    fetchFn: fjFetch,
  });
  const fjCtx = { cwd: "/tmp/fj", remote: parseGitRemoteUrl("https://codeberg.org/hina/demo.git")! };

  const fjReady = await fj.setPrDraft(fjCtx, 8, false);
  assert.equal(fjReady.ok, true);
  assert.equal(fjReady.isDraft, false);
  assert.equal(fjTitle, "fix dark mode borders");

  const fjDraft = await fj.setPrDraft(fjCtx, 8, true);
  assert.equal(fjDraft.isDraft, true);
  assert.equal(fjTitle, "WIP: fix dark mode borders");

  await assert.rejects(() => fj.rerunRun(fjCtx, 99), /Forgejo 暂不支持/);

  const ghCalls: string[][] = [];
  let failOnceWithFlag = true;
  const gh = new GitHubService(async (_file, args) => {
    ghCalls.push([...args]);
    if (args.includes("--failed") && failOnceWithFlag) {
      failOnceWithFlag = false;
      throw new Error("cannot be rerun with --failed");
    }
    return { stdout: "", stderr: "" };
  });
  const ghDraftOn = await gh.setPrDraft("/tmp/gh", 12, true);
  assert.equal(ghDraftOn.isDraft, true);
  const ghDraftOff = await gh.setPrDraft("/tmp/gh", 12, false);
  assert.equal(ghDraftOff.isDraft, false);
  const ghRerun = await gh.rerunRun("/tmp/gh", 9001);
  assert.equal(ghRerun.ok, true);
  assert.equal(ghRerun.runId, 9001);
  assert.deepEqual(ghCalls, [
    ["pr", "ready", "--undo", "12"],
    ["pr", "ready", "12"],
    ["run", "rerun", "9001", "--failed"],
    ["run", "rerun", "9001"],
  ]);
});
