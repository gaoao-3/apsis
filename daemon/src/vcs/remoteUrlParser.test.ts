import assert from "node:assert/strict";
import test from "node:test";
import type { VcsProvidersStoredSettings } from "./VcsProvidersService.ts";
import {
  normalizeConfiguredHost,
  normalizeHostBaseUrl,
  parseGitRemoteUrl,
  resolveVcsProviderForRemote,
} from "./remoteUrlParser.ts";

test("parseGitRemoteUrl parses HTTPS, SCP SSH, ssh:// with port, and nested GitLab subgroups", () => {
  const gh = parseGitRemoteUrl("https://github.com/pingdotgg/t3code.git");
  assert.ok(gh);
  assert.equal(gh.host, "github.com");
  assert.equal(gh.repoPath, "pingdotgg/t3code");
  assert.equal(gh.webBaseUrl, "https://github.com");

  const gl = parseGitRemoteUrl("git@gitlab.company.io:platform/mobile/apsis.git");
  assert.ok(gl);
  assert.equal(gl.host, "gitlab.company.io");
  assert.equal(gl.repoPath, "platform/mobile/apsis");
  assert.equal(gl.webBaseUrl, "https://gitlab.company.io");

  const fj = parseGitRemoteUrl("http://192.168.1.50:3000/hina/dotfiles.git");
  assert.ok(fj);
  assert.equal(fj.host, "192.168.1.50");
  assert.equal(fj.hostWithPort, "192.168.1.50:3000");
  assert.equal(fj.repoPath, "hina/dotfiles");
  assert.equal(fj.webBaseUrl, "http://192.168.1.50:3000");

  const sshPort = parseGitRemoteUrl("ssh://git@codeberg.org:2222/hina/demo.git");
  assert.ok(sshPort);
  assert.equal(sshPort.host, "codeberg.org");
  assert.equal(sshPort.repoPath, "hina/demo");
  assert.equal(sshPort.webBaseUrl, "https://codeberg.org");

  assert.equal(parseGitRemoteUrl("not-a-url"), null);
});

test("resolveVcsProviderForRemote routes GitHub, custom GitLab, and self-hosted Forgejo respecting enabled flags", () => {
  const settings: VcsProvidersStoredSettings = {
    github: { enabled: true, host: null, token: null },
    gitlab: { enabled: true, host: "https://git.corp.local", token: "glpat-123" },
    forgejo: { enabled: true, host: "http://192.168.1.50:3000", token: "fj-abc" },
  };

  assert.equal(
    resolveVcsProviderForRemote(parseGitRemoteUrl("git@github.com:hina/keycode.git")!, settings),
    "github",
  );
  assert.equal(
    resolveVcsProviderForRemote(parseGitRemoteUrl("https://git.corp.local/team/app.git")!, settings),
    "gitlab",
  );
  assert.equal(
    resolveVcsProviderForRemote(parseGitRemoteUrl("http://192.168.1.50:3000/hina/demo.git")!, settings),
    "forgejo",
  );

  // Disabled provider returns null
  const disabledGl: VcsProvidersStoredSettings = {
    ...settings,
    gitlab: { ...settings.gitlab, enabled: false },
  };
  assert.equal(
    resolveVcsProviderForRemote(parseGitRemoteUrl("https://git.corp.local/team/app.git")!, disabledGl),
    null,
  );

  assert.equal(normalizeConfiguredHost("https://git.corp.local/", "gitlab.com"), "git.corp.local");
  assert.equal(normalizeHostBaseUrl("codeberg.org", "codeberg.org"), "https://codeberg.org");
});
