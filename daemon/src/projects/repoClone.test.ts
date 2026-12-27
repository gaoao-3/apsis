import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  cloneRepositoryIntoWorkspace,
  normalizeCloneUrlInput,
  sanitizeCloneFolderName,
  type CloneExecFn,
} from "./repoClone.ts";

test("normalizeCloneUrlInput normalizes shorthand, Forgejo/GitHub README anchors, GitLab subgroups, and rejects unsafe URLs", () => {
  const short = normalizeCloneUrlInput("pingdotgg/t3code");
  assert.equal(short.cloneUrl, "https://github.com/pingdotgg/t3code.git");
  assert.equal(short.repoSlug, "t3code");

  const forgejoHeading = normalizeCloneUrlInput("https://codeberg.org/hina/demo/src/branch/main/README.md#quick-start");
  assert.equal(forgejoHeading.cloneUrl, "https://codeberg.org/hina/demo.git");
  assert.equal(forgejoHeading.repoSlug, "demo");

  const gitlabSubgroup = normalizeCloneUrlInput("https://gitlab.example.com/org/sub/portal/-/merge_requests/12#note_9");
  assert.equal(gitlabSubgroup.cloneUrl, "https://gitlab.example.com/org/sub/portal.git");
  assert.equal(gitlabSubgroup.repoSlug, "portal");

  const scp = normalizeCloneUrlInput("git@github.com:gaoao-3/apsis.git");
  assert.equal(scp.cloneUrl, "git@github.com:gaoao-3/apsis.git");
  assert.equal(scp.protocol, "ssh");

  assert.throws(() => normalizeCloneUrlInput("--upload-pack=evil"), /非法/);
  assert.throws(() => normalizeCloneUrlInput("file:///etc/passwd"), /不支持/);
  assert.throws(() => sanitizeCloneFolderName("../escape", "demo"), /仅支持/);
});

test("cloneRepositoryIntoWorkspace injects scoped auth header, scrubs secrets on error, and reuses existing git repo", async () => {
  const root = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-clone-test-"));
  try {
    const captured: { file: string; args: readonly string[] }[] = [];
    const mockExec: CloneExecFn = async (file, args) => {
      captured.push({ file, args });
      const target = args[args.length - 1]!;
      fs.mkdirSync(path.join(target, ".git"), { recursive: true });
      return { stdout: "", stderr: "" };
    };

    const res = await cloneRepositoryIntoWorkspace(
      {
        repoUrl: "https://gitlab.example.com/team/app/-/tree/main",
        parentDir: root,
        branch: "main",
        shallow: true,
      },
      {
        exec: mockExec,
        vcsProviders: {
          loadSettings: () => ({
            github: { enabled: true, host: null, token: null },
            gitlab: { enabled: true, host: "https://gitlab.example.com", token: null },
            forgejo: { enabled: false, host: null, token: null },
          }),
          getEffectiveToken: (id) => (id === "gitlab" ? "glpat-secret-123" : null),
        },
      },
    );

    assert.equal(res.alreadyExisted, false);
    assert.equal(res.providerId, "gitlab");
    assert.equal(res.clonedPath, path.join(root, "app"));
    assert.equal(captured[0]!.file, "git");
    assert.ok(captured[0]!.args.some((a) => a.startsWith("http.https://gitlab.example.com/.extraHeader=Authorization: Basic ")));
    assert.ok(captured[0]!.args.includes("--depth"));
    assert.ok(captured[0]!.args.includes("--branch"));

    // Second clone onto existing git repo reuses it cleanly without invoking git clone
    const reused = await cloneRepositoryIntoWorkspace(
      { repoUrl: "https://gitlab.example.com/team/app.git", parentDir: root },
      { exec: mockExec },
    );
    assert.equal(reused.alreadyExisted, true);
    assert.equal(captured.length, 1);

    // Error messages scrub base64 credentials
    const secretB64 = Buffer.from("oauth2:glpat-secret-123", "utf8").toString("base64");
    await assert.rejects(
      () =>
        cloneRepositoryIntoWorkspace(
          { repoUrl: "https://gitlab.example.com/team/fail-repo.git", parentDir: root },
          {
            exec: async () => {
              throw new Error(`fatal: Authorization: Basic ${secretB64} rejected`);
            },
            vcsProviders: {
              loadSettings: () => ({
                github: { enabled: true, host: null, token: null },
                gitlab: { enabled: true, host: "https://gitlab.example.com", token: null },
                forgejo: { enabled: false, host: null, token: null },
              }),
              getEffectiveToken: () => "glpat-secret-123",
            },
          },
        ),
      (err: unknown) => {
        const msg = err instanceof Error ? err.message : String(err);
        assert.ok(!msg.includes(secretB64), "secret should be scrubbed");
        return true;
      },
    );
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});
