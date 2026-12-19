import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { describe, it } from "node:test";
import { createDirectoryLinkSync, removeLinkSync } from "../platform.ts";
import { resolveBuiltinSkillsDir, syncBuiltinSkills } from "./builtinSkills.ts";

function makeTempDir(prefix: string): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

describe("builtinSkills", () => {
  it("bundles apsis-theme-maker skill with SKILL.md and executable pack_theme.py", () => {
    const builtinDir = resolveBuiltinSkillsDir();
    const skillDir = path.join(builtinDir, "apsis-theme-maker");
    assert.ok(fs.existsSync(path.join(skillDir, "SKILL.md")), "SKILL.md should exist");
    const scriptPath = path.join(skillDir, "scripts", "pack_theme.py");
    assert.ok(fs.existsSync(scriptPath), "scripts/pack_theme.py should exist");
    if (process.platform === "win32") {
      const firstLine = fs.readFileSync(scriptPath, "utf8").split(/\r?\n/)[0] ?? "";
      assert.ok(firstLine.startsWith("#!"), "pack_theme.py should have a shebang line");
    } else {
      const st = fs.statSync(scriptPath);
      assert.ok((st.mode & 0o111) !== 0, "pack_theme.py should be executable");
    }
  });

  it("symlinks builtin skills into gemini, managed profile, and pi directories safely", () => {
    const root = makeTempDir("keycode-builtin-skills-");
    try {
      const homeDir = path.join(root, "home");
      const dataDir = path.join(homeDir, ".keycode");
      fs.mkdirSync(path.join(dataDir, "antigravity", "profile", "config"), { recursive: true });
      fs.mkdirSync(path.join(homeDir, ".pi", "agent"), { recursive: true });

      const first = syncBuiltinSkills({ homeDir, dataDir });
      assert.ok(first.skills.includes("apsis-theme-maker"));
      assert.equal(first.synced.length, 3);
      assert.equal(first.skipped.length, 0);

      const expectedTargets = [
        path.join(homeDir, ".gemini", "config", "skills", "apsis-theme-maker"),
        path.join(dataDir, "antigravity", "profile", "config", "skills", "apsis-theme-maker"),
        path.join(homeDir, ".pi", "agent", "skills", "apsis-theme-maker"),
      ];
      for (const linkPath of expectedTargets) {
        assert.ok(fs.lstatSync(linkPath).isSymbolicLink(), `${linkPath} should be a symlink`);
        assert.ok(fs.existsSync(path.join(linkPath, "SKILL.md")));
      }

      // Idempotent second run
      const second = syncBuiltinSkills({ homeDir, dataDir });
      assert.equal(second.synced.length, 0);
      assert.equal(second.unchanged.length, 3);

      // Stale symlink gets refreshed
      const staleLink = expectedTargets[0]!;
      removeLinkSync(staleLink);
      createDirectoryLinkSync(path.join(root, "nonexistent-old-skill"), staleLink);
      const refreshed = syncBuiltinSkills({ homeDir, dataDir });
      assert.equal(refreshed.synced.length, 1);
      assert.equal(refreshed.synced[0], staleLink);
      assert.ok(fs.existsSync(path.join(staleLink, "SKILL.md")));

      // Real user-owned directory is never overwritten
      const piLink = expectedTargets[2]!;
      removeLinkSync(piLink);
      fs.mkdirSync(piLink, { recursive: true });
      fs.writeFileSync(path.join(piLink, "SKILL.md"), "# user custom override\n");
      const guarded = syncBuiltinSkills({ homeDir, dataDir });
      assert.equal(guarded.skipped.length, 1);
      assert.equal(guarded.skipped[0], piLink);
      assert.equal(
        fs.readFileSync(path.join(piLink, "SKILL.md"), "utf8"),
        "# user custom override\n",
      );
    } finally {
      fs.rmSync(root, { recursive: true, force: true });
    }
  });

  it("avoids duplicating writes when profile/config/skills already symlinks to ~/.gemini/config/skills", () => {
    const root = makeTempDir("keycode-builtin-skills-bridge-");
    try {
      const homeDir = path.join(root, "home");
      const dataDir = path.join(homeDir, ".keycode");
      const geminiSkills = path.join(homeDir, ".gemini", "config", "skills");
      const profileConfig = path.join(dataDir, "antigravity", "profile", "config");
      fs.mkdirSync(geminiSkills, { recursive: true });
      fs.mkdirSync(profileConfig, { recursive: true });
      createDirectoryLinkSync(geminiSkills, path.join(profileConfig, "skills"));

      const res = syncBuiltinSkills({ homeDir, dataDir });
      assert.equal(res.synced.length, 1);
      assert.equal(res.synced[0], path.join(geminiSkills, "apsis-theme-maker"));
    } finally {
      fs.rmSync(root, { recursive: true, force: true });
    }
  });
});
