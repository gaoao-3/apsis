import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import {
  createDirectoryLinkSync,
  normalizeLinkTarget,
  removeLinkSync,
  samePathForPlatform,
} from "../platform.ts";

export interface BuiltinSkillSyncOptions {
  builtinDir?: string;
  homeDir?: string;
  dataDir?: string;
}

export interface BuiltinSkillSyncResult {
  skills: string[];
  synced: string[];
  unchanged: string[];
  skipped: string[];
}

export function resolveBuiltinSkillsDir(): string {
  const here = path.dirname(fileURLToPath(import.meta.url));
  return path.resolve(here, "../../builtin/skills");
}

function discoverBuiltinSkills(builtinDir: string): Array<{ name: string; sourceDir: string }> {
  if (!fs.existsSync(builtinDir)) return [];
  const entries = fs.readdirSync(builtinDir, { withFileTypes: true });
  const results: Array<{ name: string; sourceDir: string }> = [];
  for (const entry of entries) {
    if (!entry.isDirectory() && !entry.isSymbolicLink()) continue;
    if (entry.name.startsWith(".")) continue;
    const sourceDir = path.join(builtinDir, entry.name);
    if (!fs.existsSync(path.join(sourceDir, "SKILL.md"))) continue;
    results.push({ name: entry.name, sourceDir });
  }
  results.sort((a, b) => a.name.localeCompare(b.name));
  return results;
}

function resolveRealOrAbs(targetPath: string): string {
  try {
    return fs.realpathSync(targetPath);
  } catch {
    return path.resolve(targetPath);
  }
}

function collectTargetSkillRoots(homeDir: string, dataDir: string): string[] {
  const roots: string[] = [];
  const geminiSkillsDir = path.join(homeDir, ".gemini", "config", "skills");
  roots.push(geminiSkillsDir);

  const profileConfigDir = path.join(dataDir, "antigravity", "profile", "config");
  if (fs.existsSync(profileConfigDir)) {
    const profileSkillsDir = path.join(profileConfigDir, "skills");
    let pointsToGemini = false;
    try {
      const st = fs.lstatSync(profileSkillsDir);
      if (st.isSymbolicLink()) {
        const resolvedLink = normalizeLinkTarget(profileSkillsDir, fs.readlinkSync(profileSkillsDir));
        const resolvedGemini = resolveRealOrAbs(geminiSkillsDir);
        pointsToGemini = samePathForPlatform(resolvedLink, resolvedGemini);
      }
    } catch {
      // profileSkillsDir does not exist yet
    }
    if (!pointsToGemini) {
      roots.push(profileSkillsDir);
    }
  }

  const piAgentDir = path.join(homeDir, ".pi", "agent");
  if (fs.existsSync(piAgentDir)) {
    roots.push(path.join(piAgentDir, "skills"));
  }

  return roots;
}

/**
 * Symlink KeyCode's bundled skills (e.g. `apsis-theme-maker`) into host agent
 * skill directories so Antigravity & Pi Coding Agent discover them automatically.
 * Never overwrites a real (non-symlink) user-owned directory.
 */
export function syncBuiltinSkills(options: BuiltinSkillSyncOptions = {}): BuiltinSkillSyncResult {
  const builtinDir = path.resolve(options.builtinDir ?? resolveBuiltinSkillsDir());
  const homeDir = path.resolve(options.homeDir ?? os.homedir());
  const dataDir = path.resolve(options.dataDir ?? path.join(homeDir, ".keycode"));

  const discovered = discoverBuiltinSkills(builtinDir);
  const result: BuiltinSkillSyncResult = {
    skills: discovered.map((s) => s.name),
    synced: [],
    unchanged: [],
    skipped: [],
  };

  if (discovered.length === 0) return result;

  const targetRoots = collectTargetSkillRoots(homeDir, dataDir);
  for (const targetRoot of targetRoots) {
    fs.mkdirSync(targetRoot, { recursive: true });
    for (const skill of discovered) {
      const linkPath = path.join(targetRoot, skill.name);
      let existingStat: fs.Stats | null = null;
      try {
        existingStat = fs.lstatSync(linkPath);
      } catch (err) {
        if ((err as NodeJS.ErrnoException).code !== "ENOENT") {
          throw err;
        }
      }

      if (existingStat) {
        if (!existingStat.isSymbolicLink()) {
          // Respect user-owned directory or file
          result.skipped.push(linkPath);
          continue;
        }
        const rawTarget = fs.readlinkSync(linkPath);
        const resolvedExisting = normalizeLinkTarget(linkPath, rawTarget);
        if (samePathForPlatform(resolvedExisting, skill.sourceDir)) {
          result.unchanged.push(linkPath);
          continue;
        }
        removeLinkSync(linkPath);
      }

      createDirectoryLinkSync(skill.sourceDir, linkPath);
      result.synced.push(linkPath);
    }
  }

  return result;
}
