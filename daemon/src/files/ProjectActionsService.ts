import fs from "node:fs";
import path from "node:path";
import type { ProjectActionItem, ProjectActionSource } from "../types.ts";

const MAX_PROJECT_ACTIONS = 24;
const SAFE_SCRIPT_NAME_RE = /^[a-zA-Z0-9._:@/-]+$/;
const SAFE_MAKE_TARGET_RE = /^[a-zA-Z0-9][a-zA-Z0-9._-]{0,48}$/;
const PREFERRED_MAKE_TARGETS = new Set([
  "dev",
  "start",
  "build",
  "test",
  "check",
  "lint",
  "typecheck",
  "fmt",
  "format",
  "clean",
  "install",
  "release",
]);

function readInsideRootText(rootReal: string, relPath: string, maxBytes = 128_000): string | null {
  try {
    const candidate = path.resolve(rootReal, relPath);
    if (!candidate.startsWith(rootReal + path.sep) && candidate !== rootReal) return null;
    if (!fs.existsSync(candidate)) return null;
    const real = fs.realpathSync(candidate);
    if (!real.startsWith(rootReal + path.sep) && real !== rootReal) return null;
    const stat = fs.statSync(real);
    if (!stat.isFile() || stat.size > maxBytes) return null;
    return fs.readFileSync(real, "utf8");
  } catch {
    return null;
  }
}

function fileExistsInsideRoot(rootReal: string, relPath: string): boolean {
  try {
    const candidate = path.resolve(rootReal, relPath);
    if (!candidate.startsWith(rootReal + path.sep)) return false;
    if (!fs.existsSync(candidate)) return false;
    const real = fs.realpathSync(candidate);
    return real.startsWith(rootReal + path.sep);
  } catch {
    return false;
  }
}

function listDirInsideRoot(rootReal: string, relDir: string): string[] {
  try {
    const candidate = path.resolve(rootReal, relDir);
    if (!candidate.startsWith(rootReal + path.sep) && candidate !== rootReal) return [];
    if (!fs.existsSync(candidate)) return [];
    const real = fs.realpathSync(candidate);
    if (!real.startsWith(rootReal + path.sep) && real !== rootReal) return [];
    const stat = fs.statSync(real);
    if (!stat.isDirectory()) return [];
    return fs.readdirSync(real).sort();
  } catch {
    return [];
  }
}

function detectNodePackageManager(rootReal: string, subDir: string): "pnpm" | "yarn" | "bun" | "npm" {
  const prefix = subDir ? `${subDir}/` : "";
  if (fileExistsInsideRoot(rootReal, `${prefix}pnpm-lock.yaml`) || fileExistsInsideRoot(rootReal, "pnpm-lock.yaml")) {
    return "pnpm";
  }
  if (fileExistsInsideRoot(rootReal, `${prefix}yarn.lock`) || fileExistsInsideRoot(rootReal, "yarn.lock")) {
    return "yarn";
  }
  if (fileExistsInsideRoot(rootReal, `${prefix}bun.lockb`) || fileExistsInsideRoot(rootReal, `${prefix}bun.lock`)) {
    return "bun";
  }
  return "npm";
}

function parsePackageJsonScripts(
  rootReal: string,
  subDir: string,
  add: (label: string, command: string, source: ProjectActionSource, description?: string | null) => void,
): void {
  const relFile = subDir ? `${subDir}/package.json` : "package.json";
  const raw = readInsideRootText(rootReal, relFile);
  if (!raw) return;
  try {
    const parsed = JSON.parse(raw) as { scripts?: Record<string, unknown> };
    const scripts = parsed?.scripts;
    if (!scripts || typeof scripts !== "object") return;
    const pm = detectNodePackageManager(rootReal, subDir);
    for (const [name, scriptCmd] of Object.entries(scripts)) {
      if (typeof scriptCmd !== "string" || !scriptCmd.trim()) continue;
      if (!SAFE_SCRIPT_NAME_RE.test(name)) continue;
      const runPart = pm === "npm" ? `npm run ${name}` : `${pm} ${name}`;
      const command = subDir ? `cd ${subDir} && ${runPart}` : runPart;
      const label = subDir ? `${subDir}:${name}` : name;
      add(label, command, "npm", scriptCmd.trim().slice(0, 80));
    }
  } catch {
    // 忽略格式异常的 package.json
  }
}

/**
 * 扫描当前工作区的快捷脚本与构建命令（严格限制在工作区真实路径内，不跟随越界软链）：
 * 优先级：.apsis/commands.json > scripts/*.sh > package.json > Makefile > Gradle / Rust / Go / Python
 */
export function discoverProjectActions(cwd: string): ProjectActionItem[] {
  if (!cwd || !fs.existsSync(cwd)) return [];
  let rootReal: string;
  try {
    rootReal = fs.realpathSync(cwd);
    if (!fs.statSync(rootReal).isDirectory()) return [];
  } catch {
    return [];
  }

  const actions: ProjectActionItem[] = [];
  const seenCommands = new Set<string>();

  const add = (
    label: string,
    command: string,
    source: ProjectActionSource,
    description: string | null = null,
  ) => {
    if (actions.length >= MAX_PROJECT_ACTIONS) return;
    const cleanLabel = label.trim().slice(0, 36);
    const cleanCmd = command.trim();
    if (!cleanLabel || !cleanCmd) return;
    if (seenCommands.has(cleanCmd)) return;
    seenCommands.add(cleanCmd);
    actions.push({
      id: `act_${actions.length + 1}_${source}`,
      label: cleanLabel,
      command: cleanCmd,
      source,
      description,
    });
  };

  // 1. 用户自定义 .apsis/commands.json
  const customRaw = readInsideRootText(rootReal, ".apsis/commands.json");
  if (customRaw) {
    try {
      const parsed = JSON.parse(customRaw) as unknown;
      const list = Array.isArray(parsed)
        ? parsed
        : parsed && typeof parsed === "object" && Array.isArray((parsed as { commands?: unknown[] }).commands)
          ? (parsed as { commands: unknown[] }).commands
          : [];
      for (const entry of list) {
        if (!entry || typeof entry !== "object") continue;
        const item = entry as { label?: unknown; command?: unknown; description?: unknown };
        if (typeof item.label === "string" && typeof item.command === "string") {
          add(
            item.label,
            item.command,
            "custom",
            typeof item.description === "string" ? item.description.slice(0, 80) : null,
          );
        }
      }
    } catch {
      // 忽略格式错误
    }
  }

  // 2. scripts/*.sh 与 daemon/scripts/*.sh
  for (const dir of ["scripts", "daemon/scripts"]) {
    for (const file of listDirInsideRoot(rootReal, dir)) {
      if (!file.endsWith(".sh") || !SAFE_SCRIPT_NAME_RE.test(file)) continue;
      const rel = `${dir}/${file}`;
      const base = file.replace(/\.sh$/, "");
      const label = dir === "scripts" ? base : `${dir.split("/")[0]}:${base}`;
      add(label, `bash ${rel}`, "script", rel);
    }
  }

  // 3. package.json scripts（根目录 + 常见一级子工程）
  parsePackageJsonScripts(rootReal, "", add);
  for (const sub of ["daemon", "web", "server", "app", "frontend", "backend"]) {
    parsePackageJsonScripts(rootReal, sub, add);
  }

  // 4. Makefile 目标
  const makefile = readInsideRootText(rootReal, "Makefile") ?? readInsideRootText(rootReal, "makefile");
  if (makefile) {
    const targets: string[] = [];
    for (const line of makefile.split(/\r?\n/)) {
      const m = /^([a-zA-Z0-9][a-zA-Z0-9._-]{0,48})\s*:(?!=)/.exec(line);
      if (!m?.[1]) continue;
      const target = m[1];
      if (!SAFE_MAKE_TARGET_RE.test(target) || target.startsWith(".")) continue;
      if (!targets.includes(target)) targets.push(target);
    }
    const sorted = [
      ...targets.filter((t) => PREFERRED_MAKE_TARGETS.has(t)),
      ...targets.filter((t) => !PREFERRED_MAKE_TARGETS.has(t)),
    ].slice(0, 8);
    for (const target of sorted) {
      add(`make ${target}`, `make ${target}`, "make", "Makefile");
    }
  }

  // 5. Android Gradle Wrapper
  if (process.platform === "win32" && fileExistsInsideRoot(rootReal, "gradlew.bat")) {
    add("Gradle 单测", ".\\gradlew.bat testDebugUnitTest", "gradle", ".\\gradlew.bat");
    add("Gradle Debug", ".\\gradlew.bat assembleDebug", "gradle", ".\\gradlew.bat");
  } else if (process.platform === "win32" && fileExistsInsideRoot(rootReal, "android/gradlew.bat")) {
    add("Android 单测", "cd android && .\\gradlew.bat testDebugUnitTest", "gradle", "android/gradlew.bat");
    add("Android Debug", "cd android && .\\gradlew.bat assembleDebug", "gradle", "android/gradlew.bat");
  } else if (fileExistsInsideRoot(rootReal, "gradlew")) {
    add("Gradle 单测", "./gradlew testDebugUnitTest", "gradle", "./gradlew");
    add("Gradle Debug", "./gradlew assembleDebug", "gradle", "./gradlew");
  } else if (fileExistsInsideRoot(rootReal, "android/gradlew")) {
    add("Android 单测", "cd android && ./gradlew testDebugUnitTest", "gradle", "android/gradlew");
    add("Android Debug", "cd android && ./gradlew assembleDebug", "gradle", "android/gradlew");
  }

  // 6. Rust / Go / Python
  if (fileExistsInsideRoot(rootReal, "Cargo.toml")) {
    add("cargo test", "cargo test", "toolchain", "Cargo.toml");
    add("cargo check", "cargo check", "toolchain", "Cargo.toml");
  }
  if (fileExistsInsideRoot(rootReal, "go.mod")) {
    add("go test", "go test ./...", "toolchain", "go.mod");
  }
  if (fileExistsInsideRoot(rootReal, "pyproject.toml") || fileExistsInsideRoot(rootReal, "pytest.ini")) {
    add("pytest", "pytest", "toolchain", "Python");
  }

  return actions;
}
