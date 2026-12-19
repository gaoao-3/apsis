import fs from "node:fs";
import os from "node:os";
import path from "node:path";

let cachedCanFileSymlink: boolean | null = null;

/**
 * 探测当前进程是否可以创建普通文件符号链接（POSIX 恒为 true；Windows 非管理员且未开开发者模式通常为 false）。
 */
export function canCreateFileSymlink(): boolean {
  if (process.platform !== "win32") return true;
  if (cachedCanFileSymlink !== null) return cachedCanFileSymlink;

  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-sym-probe-"));
  try {
    const target = path.join(dir, "target.txt");
    const link = path.join(dir, "link.txt");
    fs.writeFileSync(target, "x", "utf8");
    fs.symlinkSync(target, link, "file");
    cachedCanFileSymlink = true;
  } catch {
    cachedCanFileSymlink = false;
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
  return cachedCanFileSymlink;
}

/**
 * 生成跨平台可执行的假 Node CLI 脚本：
 * - POSIX：写带 `#!<node>` shebang 且 `0o755` 的无后缀脚本；
 * - Windows：写 `<baseName>.mjs` 与 `<baseName>.cmd` 垫片并返回 `.cmd` 路径。
 */
export function writeFakeNodeBin(
  dir: string,
  baseName: string,
  jsCode: string,
  ext: ".mjs" | ".cjs" | ".js" = ".mjs",
): string {
  fs.mkdirSync(dir, { recursive: true });
  if (process.platform === "win32") {
    const scriptPath = path.join(dir, `${baseName}${ext}`);
    const cmdPath = path.join(dir, `${baseName}.cmd`);
    fs.writeFileSync(scriptPath, jsCode, "utf8");
    const nodeExe = process.execPath.replace(/"/g, "");
    fs.writeFileSync(
      cmdPath,
      `@echo off\r\n"${nodeExe}" "%~dp0${baseName}${ext}" %*\r\n`,
      "utf8",
    );
    return cmdPath;
  }
  const binPath = path.join(dir, baseName);
  const body = jsCode.startsWith("#!") ? jsCode : `#!${process.execPath}\n${jsCode}`;
  fs.writeFileSync(binPath, body, { mode: 0o755 });
  return binPath;
}

/**
 * 为已有的 JS 脚本写入跨平台包装可执行文件：
 * - POSIX：在 `targetPath` 写入 `#!/bin/sh\nexec ... "$@"\n`；
 * - Windows：在 `${targetPath}.cmd` 写入 `@echo off\r\n"<node>" "<jsScriptPath>" %*\r\n`（若已以 `.cmd`/`.bat` 结尾则直接写）。
 */
export function writeFakeNodeWrapper(targetPath: string, jsScriptPath: string): string {
  fs.mkdirSync(path.dirname(targetPath), { recursive: true });
  if (process.platform === "win32") {
    const lower = targetPath.toLowerCase();
    const cmdPath =
      lower.endsWith(".cmd") || lower.endsWith(".bat") ? targetPath : `${targetPath}.cmd`;
    const nodeExe = process.execPath.replace(/"/g, "");
    const absScript = path.resolve(jsScriptPath).replace(/"/g, "");
    fs.writeFileSync(cmdPath, `@echo off\r\n"${nodeExe}" "${absScript}" %*\r\n`, "utf8");
    return cmdPath;
  }
  fs.writeFileSync(
    targetPath,
    `#!/bin/sh\nexec ${JSON.stringify(process.execPath)} ${JSON.stringify(jsScriptPath)} "$@"\n`,
    { mode: 0o755 },
  );
  return targetPath;
}

/** 安全关闭 SQLite 连接，避免 Windows 清理临时目录时因文件句柄占用触发 `EPERM`。 */
export function safeCloseDb(db: { readonly sqlite?: { close: () => void } } | null | undefined): void {
  try {
    db?.sqlite?.close();
  } catch {
    // ignore already closed
  }
}

/**
 * 异步清理临时目录（不阻塞事件循环），便于 Windows 下异步 `taskkill /T /F` 回收子进程后顺利删目录。
 */
export async function removeTempDirAsync(dir: string, timeoutMs = 5_000): Promise<void> {
  const deadline = Date.now() + timeoutMs;
  let lastErr: unknown;
  while (Date.now() < deadline) {
    try {
      await fs.promises.rm(dir, { recursive: true, force: true });
      return;
    } catch (err) {
      lastErr = err;
      const code = (err as NodeJS.ErrnoException)?.code;
      if (code !== "EPERM" && code !== "EBUSY" && code !== "ENOTEMPTY") {
        throw err;
      }
      await new Promise((r) => setTimeout(r, 80));
    }
  }
  if (lastErr) throw lastErr;
}
