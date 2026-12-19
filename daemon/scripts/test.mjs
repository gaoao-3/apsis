import { spawnSync } from "node:child_process";
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const daemonRoot = path.resolve(here, "..");
const srcDir = path.join(daemonRoot, "src");

const major = Number(process.versions.node.split(".")[0] ?? 0);
if (!Number.isFinite(major) || major < 24) {
  console.error(`Node.js 版本过低：${process.version}，Apsis daemon 测试需要 Node >= 24。`);
  process.exit(1);
}

console.log(`Using Node.js ${process.version}: ${process.execPath}`);

const tscBin = path.join(daemonRoot, "node_modules", "typescript", "bin", "tsc");
const tscResult = spawnSync(process.execPath, [tscBin, "--noEmit"], {
  cwd: daemonRoot,
  stdio: "inherit",
});
if (tscResult.status !== 0) {
  process.exit(tscResult.status ?? 1);
}

function collectTestFiles(dir) {
  const results = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const full = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...collectTestFiles(full));
    } else if (entry.isFile() && entry.name.endsWith(".test.ts")) {
      results.push(full);
    }
  }
  return results;
}

const testFiles = collectTestFiles(srcDir).sort();
if (testFiles.length === 0) {
  console.error("未找到任何 *.test.ts 文件。");
  process.exit(1);
}

const testResult = spawnSync(process.execPath, ["--test", ...testFiles], {
  cwd: daemonRoot,
  stdio: "inherit",
});
process.exit(testResult.status ?? 1);
