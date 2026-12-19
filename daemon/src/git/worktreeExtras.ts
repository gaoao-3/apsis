import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import path from "node:path";
import type {
  WorktreeBranchNamingStrategy,
  WorktreeSetupScriptResult,
  WorktreeSubmodulePolicy,
} from "../types.ts";

export interface RepoWorktreeConfig {
  readonly submodules: WorktreeSubmodulePolicy | null;
  readonly setupCommands: readonly string[];
  readonly baseRef: string | null;
  readonly startFromOrigin: boolean | null;
  readonly sourceFile: string | null;
}

const EMPTY_REPO_CONFIG: RepoWorktreeConfig = {
  submodules: null,
  setupCommands: [],
  baseRef: null,
  startFromOrigin: null,
  sourceFile: null,
};

export function normalizeSubmodulePolicy(raw: unknown): WorktreeSubmodulePolicy | null {
  if (typeof raw !== "string") return null;
  const trimmed = raw.trim();
  if (
    trimmed === "inherit" ||
    trimmed === "recursive" ||
    trimmed === "top-level" ||
    trimmed === "skip"
  ) {
    return trimmed;
  }
  return null;
}

export function normalizeBranchNamingStrategy(raw: unknown): WorktreeBranchNamingStrategy {
  if (raw === "semantic" || raw === "custom" || raw === "static") {
    return raw;
  }
  return "static";
}

function parseCommandList(raw: unknown): string[] {
  if (typeof raw === "string") {
    const trimmed = raw.trim();
    return trimmed ? [trimmed] : [];
  }
  if (Array.isArray(raw)) {
    const result: string[] = [];
    for (const item of raw) {
      if (typeof item === "string") {
        const trimmed = item.trim();
        if (trimmed) result.push(trimmed);
      }
    }
    return result;
  }
  return [];
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

/**
 * 读取仓库根目录下的 `apsis.json` / `.apsis.json` Worktree 配置：
 * - `worktree.submodules`: `"inherit" | "recursive" | "top-level" | "skip"`
 * - `worktree.setupScript` / `worktree.setup`: 字符串或命令数组
 * - `worktree.baseRef`: 默认基准引用
 * - `worktree.startFromOrigin`: 是否默认从远端分支创建
 */
export function loadRepoWorktreeConfig(repoRoot: string): RepoWorktreeConfig {
  const candidates = [path.join(repoRoot, "apsis.json"), path.join(repoRoot, ".apsis.json")];
  for (const candidate of candidates) {
    if (!fs.existsSync(candidate)) continue;
    try {
      const rawText = fs.readFileSync(candidate, "utf8");
      const parsed: unknown = JSON.parse(rawText);
      if (!isPlainObject(parsed)) return EMPTY_REPO_CONFIG;

      const wtObj = isPlainObject(parsed.worktree) ? parsed.worktree : {};
      const setupCommands = parseCommandList(
        wtObj.setupScript ?? wtObj.setup ?? parsed.setupScript ?? parsed.worktreeSetupScript,
      );
      const submodules = normalizeSubmodulePolicy(
        wtObj.submodules ?? wtObj.submodulePolicy ?? parsed.submodules,
      );
      const baseRefRaw = typeof wtObj.baseRef === "string" ? wtObj.baseRef.trim() : "";
      const startFromOrigin =
        typeof wtObj.startFromOrigin === "boolean" ? wtObj.startFromOrigin : null;

      return {
        submodules,
        setupCommands,
        baseRef: baseRefRaw || null,
        startFromOrigin,
        sourceFile: candidate,
      };
    } catch {
      return EMPTY_REPO_CONFIG;
    }
  }
  return EMPTY_REPO_CONFIG;
}

export function inferSemanticBranchPrefix(hint: string): string {
  const text = hint.toLowerCase();
  if (/(fix|bug|error|crash|hotfix|修复|报错|崩溃|异常|问题|故障)/.test(text)) {
    return "fix/";
  }
  if (/(refactor|cleanup|clean up|rename|重构|整理|拆解)/.test(text)) {
    return "refactor/";
  }
  if (/(doc|docs|readme|comment|文档|说明|注释)/.test(text)) {
    return "docs/";
  }
  if (/(test|spec|junit|单测|测试)/.test(text)) {
    return "test/";
  }
  if (/(perf|performance|lag|fps|卡顿|性能|提速)/.test(text)) {
    return "perf/";
  }
  if (/(chore|bump|release|deps|upgrade|发版|依赖|升级|配置)/.test(text)) {
    return "chore/";
  }
  return "feat/";
}

function sanitizeGitRefSegment(raw: string): string {
  return raw
    .replace(/[\s~^:?*\[\\\x00-\x1f\x7f]+/g, "-")
    .replace(/\.{2,}/g, "-")
    .replace(/@\{/g, "-")
    .replace(/\/{2,}/g, "/")
    .replace(/^[-/.]+|[-/.]+$/g, "");
}

export function suggestWorktreeBranchName(input: {
  readonly hint?: string | null;
  readonly strategy?: WorktreeBranchNamingStrategy | string | null;
  readonly prefix?: string | null;
  readonly suffix?: string | null;
}): string {
  const hint = input.hint?.trim() ?? "";
  const strategy = normalizeBranchNamingStrategy(input.strategy);
  const tokens = hint.toLowerCase().match(/[a-z0-9]+/g) ?? [];
  const asciiSlug = tokens.join("-").slice(0, 28).replace(/^-+|-+$/g, "");
  const cleanSuffix =
    input.suffix?.trim().toLowerCase().replace(/[^a-z0-9]+/g, "").slice(0, 8) ||
    crypto.randomBytes(2).toString("hex");

  const slug =
    asciiSlug.length === 0
      ? `wt-${cleanSuffix}`
      : asciiSlug.length < 4
        ? `${asciiSlug}-${cleanSuffix}`
        : asciiSlug;

  let branch: string;
  if (strategy === "semantic") {
    branch = `${inferSemanticBranchPrefix(hint)}${slug}`;
  } else if (strategy === "custom") {
    branch = slug;
  } else {
    const cleanPrefix = sanitizeGitRefSegment(input.prefix ?? "");
    branch = cleanPrefix ? `${cleanPrefix}/${slug}` : slug;
  }

  const safe = sanitizeGitRefSegment(branch).slice(0, 80).replace(/[-/.]+$/g, "");
  return safe || `wt-${cleanSuffix}`;
}

export async function runWorktreeSetupScript(input: {
  readonly worktreePath: string;
  readonly mainRoot: string;
  readonly branch: string;
  readonly baseRef: string;
  readonly commands: readonly string[];
  readonly timeoutMs?: number;
}): Promise<WorktreeSetupScriptResult> {
  if (input.commands.length === 0) {
    return { ran: false, ok: true, command: "" };
  }
  const command = input.commands.join(" && ");
  const isWindows = process.platform === "win32";
  const shellBin = isWindows ? "cmd.exe" : "/bin/sh";
  const shellArgs = isWindows ? ["/d", "/s", "/c", command] : ["-lc", command];

  return new Promise((resolve) => {
    execFile(
      shellBin,
      shellArgs,
      {
        cwd: input.worktreePath,
        timeout: input.timeoutMs ?? 120_000,
        maxBuffer: 2 * 1024 * 1024,
        ...(isWindows ? { windowsVerbatimArguments: true } : {}),
        env: {
          ...process.env,
          GIT_TERMINAL_PROMPT: "0",
          APSIS_WORKTREE_PATH: input.worktreePath,
          APSIS_MAIN_ROOT: input.mainRoot,
          APSIS_WORKTREE_BRANCH: input.branch,
          APSIS_BASE_REF: input.baseRef,
        },
      },
      (error, stdout, stderr) => {
        const combinedOutput = [stdout, stderr]
          .map((part) => (part ?? "").trim())
          .filter(Boolean)
          .join("\n")
          .slice(0, 4000);
        if (error) {
          resolve({
            ran: true,
            ok: false,
            command,
            ...(combinedOutput ? { output: combinedOutput } : {}),
            error: (stderr || error.message || "初始化脚本执行失败").trim().slice(0, 500),
          });
        } else {
          resolve({
            ran: true,
            ok: true,
            command,
            ...(combinedOutput ? { output: combinedOutput } : {}),
          });
        }
      },
    );
  });
}
