import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";
import {
  VcsProvidersService,
  isVcsProviderId,
  maskSecretToken,
  type VcsExecFn,
} from "./VcsProvidersService.ts";

function makeTempDb(t: test.TestContext): KeyCodeDatabase {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-vcs-test-"));
  const db = new KeyCodeDatabase(path.join(dir, "test.sqlite"));
  t.after(() => {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  });
  return db;
}

test("maskSecretToken and isVcsProviderId behave safely", () => {
  assert.equal(maskSecretToken(null), null);
  assert.equal(maskSecretToken("short"), "••••");
  assert.equal(maskSecretToken("ghp_1234567890abcd"), "ghp_••••abcd");
  assert.equal(isVcsProviderId("github"), true);
  assert.equal(isVcsProviderId("gitlab"), true);
  assert.equal(isVcsProviderId("forgejo"), true);
  assert.equal(isVcsProviderId("bitbucket"), false);
});

test("VcsProvidersService detects CLI versions/auth and masks saved tokens", async (t) => {
  const db = makeTempDb(t);
  let lastGhEnv: NodeJS.ProcessEnv | undefined;
  const fakeExec: VcsExecFn = async (file, args, opts) => {
    if (file === "gh" && args[0] === "--version") {
      return { stdout: "gh version 2.46.0 (2025-12-13 Ubuntu)\n", stderr: "" };
    }
    if (file === "gh" && args[0] === "auth") {
      lastGhEnv = opts.env;
      return {
        stdout: "",
        stderr: "github.com\n  ✓ Logged in to github.com account gaoao-3 (keyring)\n",
      };
    }
    const err = new Error(`spawn ${file} ENOENT`);
    throw err;
  };

  const svc = new VcsProvidersService(db, fakeExec);
  const initial = await svc.listProviders();
  assert.equal(initial.providers.length, 3);

  const gh0 = initial.providers.find((p) => p.id === "github")!;
  assert.equal(gh0.enabled, true);
  assert.equal(gh0.installed, true);
  assert.equal(gh0.authenticated, true);
  assert.equal(gh0.account, "gaoao-3");
  assert.equal(gh0.authSource, "cli");
  assert.equal(gh0.hasToken, false);

  const gl0 = initial.providers.find((p) => p.id === "gitlab")!;
  assert.equal(gl0.enabled, false);
  assert.equal(gl0.installed, false);
  assert.equal(gl0.authenticated, false);

  // Save GitHub token override + Forgejo host/token
  const updated = await svc.updateProvider("github", { token: "ghp_secret_token_9999" });
  const gh1 = updated.providers.find((p) => p.id === "github")!;
  assert.equal(gh1.hasToken, true);
  assert.equal(gh1.tokenPreview, "ghp_••••9999");
  assert.equal(gh1.authSource, "token");
  assert.equal(lastGhEnv?.GH_TOKEN, "ghp_secret_token_9999");
  assert.ok(!JSON.stringify(updated).includes("ghp_secret_token_9999"), "raw token must never leak in API response");

  const fjUpdated = await svc.updateProvider("forgejo", {
    enabled: true,
    host: "git.example.com",
    token: "fj_token_123456",
  });
  const fj1 = fjUpdated.providers.find((p) => p.id === "forgejo")!;
  assert.equal(fj1.enabled, true);
  assert.equal(fj1.host, "git.example.com");
  assert.equal(fj1.authenticated, true);
  assert.equal(fj1.hasToken, true);

  // Clear GitHub token restores CLI auth
  const cleared = await svc.updateProvider("github", { clearToken: true });
  const gh2 = cleared.providers.find((p) => p.id === "github")!;
  assert.equal(gh2.hasToken, false);
  assert.equal(gh2.authSource, "cli");
});
