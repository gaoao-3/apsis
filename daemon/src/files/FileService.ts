import { execFile } from "node:child_process";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { nativeGrepFiles, nativeSearchFiles } from "../native/nativeBridge.ts";
import { prepareCommandForSpawn } from "../platform.ts";
import type { AttachmentRef } from "../types.ts";

export interface CodeSearchMatch {
  readonly relativePath: string;
  readonly line: number;
  readonly column: number;
  readonly lineText: string;
  readonly matchText: string;
}

export interface CodeSearchResult {
  readonly query: string;
  readonly matches: readonly CodeSearchMatch[];
  readonly truncated: boolean;
  readonly engine: "native" | "rg" | "node";
  readonly durationMs: number;
}

export interface FileEntry {
  readonly name: string;
  readonly relativePath: string;
  readonly kind: "directory" | "file";
  readonly sizeBytes: number;
}

export interface FilePreview {
  readonly relativePath: string;
  readonly name: string;
  readonly isBinary: boolean;
  readonly truncated: boolean;
  readonly sizeBytes: number;
  readonly content: string | null;
  readonly sha256?: string | null;
}

export interface FileWriteResult {
  readonly ok: true;
  readonly relativePath: string;
  readonly sizeBytes: number;
  readonly sha256: string;
}

export interface FileWriteError {
  readonly ok: false;
  readonly error: string;
  readonly conflict?: boolean;
}

const IGNORED_DIRS = new Set([".git", "node_modules", ".gradle", "build", "dist", ".next"]);

export const MAX_ATTACHMENT_BYTES = 16 * 1024 * 1024;
export const MAX_RAW_DOWNLOAD_BYTES = 64 * 1024 * 1024;
const MAX_REGEX_QUERY_LEN = 200;
const NODE_SEARCH_BUDGET_MS = 3_000;

export type WorkspaceRawFileResult =
  | {
      readonly ok: true;
      readonly absPath: string;
      readonly relativePath: string;
      readonly name: string;
      readonly sizeBytes: number;
      readonly mimeType: string;
    }
  | {
      readonly ok: false;
      readonly status: 400 | 404 | 413;
      readonly error: string;
    };

export function inferMimeTypeFromFileName(fileName: string): string {
  const lower = fileName.trim().toLowerCase();
  if (lower.endsWith(".apsis-theme.zip") || lower.endsWith(".zip")) {
    return "application/zip";
  }
  if (lower.endsWith(".apsis-theme.png") || lower.endsWith(".cmo.png") || lower.endsWith(".png")) {
    return "image/png";
  }
  const dot = lower.lastIndexOf(".");
  const ext = dot >= 0 ? lower.slice(dot) : "";
  switch (ext) {
    case ".jpg":
    case ".jpeg":
      return "image/jpeg";
    case ".webp":
      return "image/webp";
    case ".gif":
      return "image/gif";
    case ".svg":
      return "image/svg+xml";
    case ".pdf":
      return "application/pdf";
    case ".apk":
      return "application/vnd.android.package-archive";
    case ".json":
      return "application/json; charset=utf-8";
    case ".csv":
      return "text/csv; charset=utf-8";
    case ".html":
    case ".htm":
      return "text/html; charset=utf-8";
    case ".md":
    case ".markdown":
      return "text/markdown; charset=utf-8";
    case ".txt":
    case ".log":
    case ".kt":
    case ".java":
    case ".ts":
    case ".tsx":
    case ".js":
    case ".jsx":
    case ".py":
    case ".sh":
    case ".yml":
    case ".yaml":
    case ".xml":
    case ".toml":
    case ".ini":
    case ".env":
      return "text/plain; charset=utf-8";
    case ".mp3":
      return "audio/mpeg";
    case ".wav":
      return "audio/wav";
    case ".ogg":
      return "audio/ogg";
    case ".m4a":
      return "audio/mp4";
    case ".mp4":
      return "video/mp4";
    case ".webm":
      return "video/webm";
    default:
      return "application/octet-stream";
  }
}

export function resolveWorkspaceRawFile(
  root: string,
  relPath: string,
  maxBytes = MAX_RAW_DOWNLOAD_BYTES,
): WorkspaceRawFileResult {
  const cleanRel = relPath.replace(/\\/g, "/").trim().replace(/^\/+/, "");
  if (!cleanRel) {
    return { ok: false, status: 400, error: "缺少 path 参数" };
  }
  const segments = cleanRel.split("/").filter(Boolean);
  if (segments.includes("..") || segments.includes(".git")) {
    return { ok: false, status: 404, error: "文件不存在或禁止下载" };
  }
  const target = resolveInsideRoot(root, cleanRel);
  if (!target || !fs.existsSync(target)) {
    return { ok: false, status: 404, error: "文件不存在" };
  }
  const stat = fs.statSync(target);
  if (!stat.isFile()) {
    return { ok: false, status: 404, error: "目标路径不是普通文件" };
  }
  if (stat.size > maxBytes) {
    return { ok: false, status: 413, error: "文件体积超过下载上限" };
  }
  const name = path.basename(target);
  return {
    ok: true,
    absPath: target,
    relativePath: path.relative(path.resolve(root), target).replace(/\\/g, "/"),
    name,
    sizeBytes: stat.size,
    mimeType: inferMimeTypeFromFileName(name),
  };
}

export function resolveInsideRoot(root: string, relPath = ""): string | null {
  const resolvedRoot = path.resolve(root);
  const cleaned = relPath.replace(/^[\\/]+/, "");
  const target = path.resolve(resolvedRoot, cleaned);
  const rel = path.relative(resolvedRoot, target);
  if (rel.startsWith("..") || path.isAbsolute(rel)) {
    return null;
  }
  // 校验真实路径（含最近既有祖先与悬空软链检测），防止工作区内软链接逃逸到敏感系统目录
  try {
    const realRoot = fs.realpathSync(resolvedRoot);
    try {
      const lstat = fs.lstatSync(target);
      if (lstat.isSymbolicLink() && !fs.existsSync(target)) {
        // 拒绝悬空符号链接（防止写文件经悬空软链在工作区外建文件）
        return null;
      }
    } catch {
      // 目标尚不存在：继续校验最近既有祖先
    }
    if (fs.existsSync(target)) {
      const realTarget = fs.realpathSync(target);
      const realRel = path.relative(realRoot, realTarget);
      if (realRel.startsWith("..") || path.isAbsolute(realRel)) {
        return null;
      }
      return realTarget;
    }
    // 目标尚不存在：向上回溯至最近已存在的目录并用 realpathSync 验证仍在 realRoot 内
    let ancestor = path.dirname(target);
    const trailingSegments: string[] = [path.basename(target)];
    while (!fs.existsSync(ancestor)) {
      trailingSegments.unshift(path.basename(ancestor));
      const parent = path.dirname(ancestor);
      if (parent === ancestor) return null;
      ancestor = parent;
    }
    const realAncestor = fs.realpathSync(ancestor);
    const ancRel = path.relative(realRoot, realAncestor);
    if (ancRel.startsWith("..") || path.isAbsolute(ancRel)) {
      return null;
    }
    return path.join(realAncestor, ...trailingSegments);
  } catch {
    return null;
  }
}

export function browseHostFolders(dirPath?: string): {
  readonly currentPath: string;
  readonly parentPath: string | null;
  readonly entries: readonly { readonly name: string; readonly fullPath: string; readonly isGitRepo: boolean }[];
} {
  const raw = dirPath?.trim() || os.homedir();
  const currentPath = path.resolve(raw);
  const parent = path.dirname(currentPath);
  const parentPath = parent !== currentPath ? parent : null;

  let names: string[] = [];
  try {
    names = fs.readdirSync(currentPath);
  } catch {
    return { currentPath, parentPath, entries: [] };
  }

  const entries: Array<{ readonly name: string; readonly fullPath: string; readonly isGitRepo: boolean }> = [];
  for (const name of names.sort((a, b) => a.localeCompare(b))) {
    if (name.startsWith(".")) continue;
    const fullPath = path.join(currentPath, name);
    try {
      const stat = fs.statSync(fullPath);
      if (!stat.isDirectory()) continue;
      const isGitRepo = fs.existsSync(path.join(fullPath, ".git"));
      entries.push({ name, fullPath, isGitRepo });
    } catch {
      // skip unreadable entries
    }
  }
  return { currentPath, parentPath, entries };
}

export function listWorkspaceDirectory(root: string, relPath = ""): FileEntry[] | null {
  const target = resolveInsideRoot(root, relPath);
  if (!target || !fs.existsSync(target)) return null;

  let dirents: fs.Dirent[];
  try {
    dirents = fs.readdirSync(target, { withFileTypes: true });
  } catch {
    return null;
  }

  const resolvedRoot = path.resolve(root);
  const results: FileEntry[] = [];
  for (const d of dirents) {
    if (d.name === ".git" || d.name === "node_modules") continue;
    const full = path.join(target, d.name);
    if (d.isSymbolicLink() && !resolveInsideRoot(resolvedRoot, path.relative(resolvedRoot, full))) {
      continue;
    }
    const kind = d.isDirectory() ? "directory" : "file";
    let sizeBytes = 0;
    if (kind === "file") {
      try {
        sizeBytes = fs.statSync(full).size;
      } catch {
        sizeBytes = 0;
      }
    }
    results.push({
      name: d.name,
      relativePath: path.relative(resolvedRoot, full).replace(/\\/g, "/"),
      kind,
      sizeBytes,
    });
  }

  results.sort((a, b) => {
    if (a.kind !== b.kind) return a.kind === "directory" ? -1 : 1;
    return a.name.localeCompare(b.name);
  });
  return results;
}

export function readWorkspaceFilePreview(root: string, relPath: string): FilePreview | null {
  const cleanSegments = relPath.replace(/\\/g, "/").split("/").filter(Boolean);
  if (cleanSegments.includes(".git")) return null;
  const target = resolveInsideRoot(root, relPath);
  if (!target || !fs.existsSync(target)) return null;
  const stat = fs.statSync(target);
  if (!stat.isFile()) return null;

  const MAX_BYTES = 512 * 1024;
  const truncated = stat.size > MAX_BYTES;
  const readLen = Math.min(stat.size, MAX_BYTES);
  const fd = fs.openSync(target, "r");
  const buf = Buffer.alloc(readLen);
  try {
    fs.readSync(fd, buf, 0, readLen, 0);
  } finally {
    fs.closeSync(fd);
  }

  const sample = buf.subarray(0, Math.min(4096, buf.length));
  const isBinary = sample.includes(0);
  const sha256 =
    !isBinary && !truncated
      ? crypto.createHash("sha256").update(buf).digest("hex")
      : null;

  const canonicalRoot = (() => {
    try {
      return fs.realpathSync(path.resolve(root));
    } catch {
      return path.resolve(root);
    }
  })();

  return {
    relativePath: path.relative(canonicalRoot, target).replace(/\\/g, "/"),
    name: path.basename(target),
    isBinary,
    truncated,
    sizeBytes: stat.size,
    content: isBinary ? null : buf.toString("utf8"),
    sha256,
  };
}

export function writeWorkspaceFile(input: {
  readonly root: string;
  readonly relPath: string;
  readonly content: string;
  readonly expectedSha256?: string | null;
}): FileWriteResult | FileWriteError {
  const cleanRel = input.relPath.replace(/\\/g, "/").trim().replace(/^\/+/, "");
  if (!cleanRel) {
    return { ok: false, error: "缺少目标文件路径" };
  }
  const segments = cleanRel.split("/").filter(Boolean);
  if (segments.includes("..") || segments.includes(".git")) {
    return { ok: false, error: "禁止写入受保护目录或越界路径" };
  }
  if (input.content.includes("\u0000")) {
    return { ok: false, error: "不支持写入包含二进制空字节的内容" };
  }
  const buf = Buffer.from(input.content, "utf8");
  const MAX_EDIT_BYTES = 512 * 1024;
  if (buf.length > MAX_EDIT_BYTES) {
    return { ok: false, error: "文件体积超过 512 KB 移动端编辑上限" };
  }

  const target = resolveInsideRoot(input.root, cleanRel);
  if (!target) {
    return { ok: false, error: "文件路径越界或命中非法软链接" };
  }

  const canonicalRoot = (() => {
    try {
      return fs.realpathSync(path.resolve(input.root));
    } catch {
      return path.resolve(input.root);
    }
  })();

  // 若目标尚不存在，也校验父目录真实路径仍在工作区内（兼容软链根目录如 /tmp -> /private/tmp）
  const parentDir = path.dirname(target);
  const resolvedParent = resolveInsideRoot(canonicalRoot, path.relative(canonicalRoot, parentDir));
  if (!resolvedParent) {
    return { ok: false, error: "父目录路径越界或命中非法软链接" };
  }

  let existingMode: number | null = null;
  if (fs.existsSync(target)) {
    const stat = fs.lstatSync(target);
    if (stat.isSymbolicLink()) {
      return { ok: false, error: "拒绝直接覆盖符号链接目标" };
    }
    if (!stat.isFile()) {
      return { ok: false, error: "目标路径不是普通文件" };
    }
    existingMode = stat.mode & 0o777;
    if (input.expectedSha256 && input.expectedSha256.trim().length > 0) {
      const currentHash = crypto.createHash("sha256").update(fs.readFileSync(target)).digest("hex");
      if (currentHash !== input.expectedSha256.trim().toLowerCase()) {
        return {
          ok: false,
          conflict: true,
          error: "文件已在宿主端发生外部修改，请重新加载后再保存",
        };
      }
    }
  } else {
    fs.mkdirSync(resolvedParent, { recursive: true });
  }

  // 同目录临时文件 + rename 原子落盘，防写入中断损坏源码
  const tmpPath = path.join(resolvedParent, `.apsis-edit-${crypto.randomBytes(6).toString("hex")}.tmp`);
  try {
    fs.writeFileSync(tmpPath, buf, existingMode !== null ? { mode: existingMode } : undefined);
    fs.renameSync(tmpPath, target);
  } catch (err) {
    try {
      if (fs.existsSync(tmpPath)) fs.unlinkSync(tmpPath);
    } catch {
      // ignore cleanup error
    }
    return { ok: false, error: err instanceof Error ? err.message : "写入文件失败" };
  }

  const nextHash = crypto.createHash("sha256").update(buf).digest("hex");
  return {
    ok: true,
    relativePath: path.relative(canonicalRoot, target).replace(/\\/g, "/"),
    sizeBytes: buf.length,
    sha256: nextHash,
  };
}

function resolveNearestExistingAncestorInsideRoot(root: string, target: string): string | null {
  try {
    const realRoot = fs.realpathSync(path.resolve(root));
    let cur = path.dirname(target);
    while (!fs.existsSync(cur)) {
      const parent = path.dirname(cur);
      if (parent === cur) return null;
      cur = parent;
    }
    const realAncestor = fs.realpathSync(cur);
    const rel = path.relative(realRoot, realAncestor);
    if (rel.startsWith("..") || path.isAbsolute(rel)) return null;
    return realAncestor;
  } catch {
    return null;
  }
}

/**
 * Wave P10-2：在工作区内安全新建文件或文件夹（禁止越界、.git、覆盖既有条目或软链接逃逸）。
 */
export function createWorkspaceEntry(input: {
  readonly root: string;
  readonly relPath: string;
  readonly kind: "file" | "directory";
  readonly content?: string;
}):
  | { readonly ok: true; readonly relativePath: string; readonly kind: "file" | "directory" }
  | { readonly ok: false; readonly error: string } {
  const cleanRel = input.relPath.replace(/\\/g, "/").trim().replace(/^\/+/, "").replace(/\/+$/, "");
  if (!cleanRel) {
    return { ok: false, error: "请输入有效的文件或目录路径" };
  }
  const segments = cleanRel.split("/").filter(Boolean);
  if (segments.length === 0 || segments.some((s) => s === "." || s === ".." || s === ".git" || s.includes("\u0000"))) {
    return { ok: false, error: "禁止创建受保护目录或非法路径" };
  }
  const content = input.content ?? "";
  if (input.kind === "file" && content.includes("\u0000")) {
    return { ok: false, error: "不支持写入包含二进制空字节的内容" };
  }
  const MAX_CREATE_BYTES = 512 * 1024;
  if (input.kind === "file" && Buffer.byteLength(content, "utf8") > MAX_CREATE_BYTES) {
    return { ok: false, error: "初始文件内容超过 512 KB 上限" };
  }
  const target = resolveInsideRoot(input.root, cleanRel);
  if (!target) {
    return { ok: false, error: "目标路径越界或命中非法软链接" };
  }
  if (!resolveNearestExistingAncestorInsideRoot(input.root, target)) {
    return { ok: false, error: "父目录路径越界或命中非法软链接" };
  }
  try {
    fs.lstatSync(target);
    return { ok: false, error: "同名文件或目录已存在" };
  } catch {
    // target does not exist (not even as a dangling symlink)
  }
  try {
    if (input.kind === "directory") {
      fs.mkdirSync(target, { recursive: true });
    } else {
      fs.mkdirSync(path.dirname(target), { recursive: true });
      const flags =
        fs.constants.O_WRONLY |
        fs.constants.O_CREAT |
        fs.constants.O_EXCL |
        (typeof fs.constants.O_NOFOLLOW === "number" ? fs.constants.O_NOFOLLOW : 0);
      const fd = fs.openSync(target, flags, 0o644);
      try {
        fs.writeFileSync(fd, content, "utf8");
      } finally {
        fs.closeSync(fd);
      }
    }
  } catch (err) {
    return { ok: false, error: err instanceof Error ? err.message : "创建失败" };
  }
  const canonicalRoot = (() => {
    try {
      return fs.realpathSync(path.resolve(input.root));
    } catch {
      return path.resolve(input.root);
    }
  })();
  return {
    ok: true,
    relativePath: path.relative(canonicalRoot, target).replace(/\\/g, "/"),
    kind: input.kind,
  };
}

/**
 * Wave P10-2：安全删除工作区内的单个文件或空目录（拒绝根目录、.git、非空目录与越界软链接）。
 */
export function deleteWorkspaceEntry(input: {
  readonly root: string;
  readonly relPath: string;
}):
  | { readonly ok: true; readonly relativePath: string; readonly kind: "file" | "directory" }
  | { readonly ok: false; readonly error: string } {
  const cleanRel = input.relPath.replace(/\\/g, "/").trim().replace(/^\/+/, "").replace(/\/+$/, "");
  if (!cleanRel) {
    return { ok: false, error: "缺少目标路径" };
  }
  const segments = cleanRel.split("/").filter(Boolean);
  if (segments.length === 0 || segments.some((s) => s === "." || s === ".." || s === ".git" || s.includes("\u0000"))) {
    return { ok: false, error: "禁止删除受保护目录或非法路径" };
  }
  const resolvedRoot = path.resolve(input.root);
  const rawTarget = path.resolve(resolvedRoot, cleanRel);
  const rawRel = path.relative(resolvedRoot, rawTarget);
  if (!rawRel || rawRel.startsWith("..") || path.isAbsolute(rawRel)) {
    return { ok: false, error: "目标路径越界" };
  }
  if (!fs.existsSync(rawTarget)) {
    return { ok: false, error: "文件或目录不存在" };
  }
  const stat = fs.lstatSync(rawTarget);
  if (stat.isSymbolicLink()) {
    return { ok: false, error: "为防误操作，暂不支持直接删除符号链接" };
  }
  const safeTarget = resolveInsideRoot(input.root, cleanRel);
  if (!safeTarget || safeTarget === fs.realpathSync(resolvedRoot)) {
    return { ok: false, error: "目标路径越界或不可删除" };
  }
  try {
    if (stat.isDirectory()) {
      const children = fs.readdirSync(safeTarget);
      if (children.length > 0) {
        return { ok: false, error: "为防误删，仅支持删除文件或空目录" };
      }
      fs.rmdirSync(safeTarget);
      return {
        ok: true,
        relativePath: path.relative(resolvedRoot, rawTarget).replace(/\\/g, "/"),
        kind: "directory",
      };
    }
    fs.unlinkSync(safeTarget);
    return {
      ok: true,
      relativePath: path.relative(resolvedRoot, rawTarget).replace(/\\/g, "/"),
      kind: "file",
    };
  } catch (err) {
    return { ok: false, error: err instanceof Error ? err.message : "删除失败" };
  }
}

/**
 * Wave P11-2：安全重命名或移动工作区内的文件/目录（严格防越界、.git、覆盖既有条目及目录移入自身）。
 */
export function renameWorkspaceEntry(input: {
  readonly root: string;
  readonly fromPath: string;
  readonly toPath: string;
}):
  | {
      readonly ok: true;
      readonly fromPath: string;
      readonly toPath: string;
      readonly kind: "file" | "directory";
    }
  | { readonly ok: false; readonly error: string } {
  const cleanFrom = input.fromPath.replace(/\\/g, "/").trim().replace(/^\/+/, "").replace(/\/+$/, "");
  const cleanTo = input.toPath.replace(/\\/g, "/").trim().replace(/^\/+/, "").replace(/\/+$/, "");
  if (!cleanFrom || !cleanTo) {
    return { ok: false, error: "缺少源路径或目标路径" };
  }
  if (cleanFrom === cleanTo) {
    return { ok: false, error: "目标路径与原路径相同" };
  }
  const fromSegs = cleanFrom.split("/").filter(Boolean);
  const toSegs = cleanTo.split("/").filter(Boolean);
  const invalidSeg = (s: string) => s === "." || s === ".." || s === ".git" || s.includes("\u0000");
  if (fromSegs.length === 0 || toSegs.length === 0 || fromSegs.some(invalidSeg) || toSegs.some(invalidSeg)) {
    return { ok: false, error: "禁止操作受保护目录或非法路径" };
  }
  if (cleanTo.startsWith(`${cleanFrom}/`)) {
    return { ok: false, error: "不能将目录移动到其自身子目录中" };
  }

  const resolvedRoot = path.resolve(input.root);
  const rawFrom = path.resolve(resolvedRoot, cleanFrom);
  const rawTo = path.resolve(resolvedRoot, cleanTo);
  const relFrom = path.relative(resolvedRoot, rawFrom);
  const relTo = path.relative(resolvedRoot, rawTo);
  if (!relFrom || relFrom.startsWith("..") || path.isAbsolute(relFrom)) {
    return { ok: false, error: "源路径越界" };
  }
  if (!relTo || relTo.startsWith("..") || path.isAbsolute(relTo)) {
    return { ok: false, error: "目标路径越界" };
  }
  if (!fs.existsSync(rawFrom)) {
    return { ok: false, error: "源文件或目录不存在" };
  }
  const fromStat = fs.lstatSync(rawFrom);
  if (fromStat.isSymbolicLink()) {
    return { ok: false, error: "为防越界，暂不支持直接重命名符号链接" };
  }
  const safeFrom = resolveInsideRoot(input.root, cleanFrom);
  if (!safeFrom || safeFrom === fs.realpathSync(resolvedRoot)) {
    return { ok: false, error: "源路径越界或不可移动" };
  }
  const safeTo = resolveInsideRoot(input.root, cleanTo);
  if (!safeTo || !resolveNearestExistingAncestorInsideRoot(input.root, safeTo)) {
    return { ok: false, error: "目标路径越界或命中非法软链接" };
  }
  if (fs.existsSync(safeTo)) {
    return { ok: false, error: "目标路径已存在同名文件或目录" };
  }
  const kind: "file" | "directory" = fromStat.isDirectory() ? "directory" : "file";
  try {
    fs.mkdirSync(path.dirname(safeTo), { recursive: true });
    fs.renameSync(safeFrom, safeTo);
  } catch (err) {
    return { ok: false, error: err instanceof Error ? err.message : "重命名失败" };
  }
  return {
    ok: true,
    fromPath: path.relative(resolvedRoot, rawFrom).replace(/\\/g, "/"),
    toPath: path.relative(resolvedRoot, rawTo).replace(/\\/g, "/"),
    kind,
  };
}

export function searchWorkspaceFiles(root: string, query: string, limit = 50): string[] {
  const resolvedRoot = path.resolve(root);
  const nativeMatches = nativeSearchFiles(resolvedRoot, query, limit);
  if (nativeMatches !== null) {
    return nativeMatches.slice(0, limit);
  }

  const needle = query.trim().toLowerCase();
  const matches: string[] = [];

  const walk = (dir: string, depth: number) => {
    if (depth > 12 || matches.length >= limit * 4) return;
    let dirents: fs.Dirent[];
    try {
      dirents = fs.readdirSync(dir, { withFileTypes: true });
    } catch {
      return;
    }
    for (const d of dirents) {
      if (IGNORED_DIRS.has(d.name)) continue;
      const full = path.join(dir, d.name);
      if (d.isDirectory()) {
        walk(full, depth + 1);
      } else if (d.isFile()) {
        const rel = path.relative(resolvedRoot, full).replace(/\\/g, "/");
        if (!needle || rel.toLowerCase().includes(needle)) {
          matches.push(rel);
          if (matches.length >= limit) return;
        }
      }
    }
  };

  walk(resolvedRoot, 0);
  return matches.slice(0, limit);
}

export interface CodeSearchOptions {
  readonly caseSensitive?: boolean;
  readonly regex?: boolean;
  readonly limit?: number;
  /** 仅用于测试强制走纯 Node 回退路径。 */
  readonly forceNodeFallback?: boolean;
}

export async function searchWorkspaceContent(
  root: string,
  query: string,
  options: CodeSearchOptions = {},
): Promise<CodeSearchResult> {
  const started = Date.now();
  const trimmed = query.trim();
  const limit = Math.max(1, Math.min(options.limit ?? 80, 200));
  if (!trimmed) {
    return { query: "", matches: [], truncated: false, engine: "node", durationMs: 0 };
  }

  const resolvedRoot = path.resolve(root);
  if (!options.forceNodeFallback) {
    const nativeRes = nativeGrepFiles(resolvedRoot, trimmed, {
      caseSensitive: options.caseSensitive ?? false,
      regex: options.regex ?? false,
      limit,
    });
    if (nativeRes) {
      return {
        query: trimmed,
        matches: nativeRes.matches,
        truncated: nativeRes.truncated,
        engine: "native",
        durationMs: Date.now() - started,
      };
    }

    const rgRes = await tryRipgrepSearch(resolvedRoot, trimmed, {
      caseSensitive: options.caseSensitive ?? false,
      regex: options.regex ?? false,
      limit,
    });
    if (rgRes) {
      return {
        query: trimmed,
        matches: rgRes.matches,
        truncated: rgRes.truncated,
        engine: "rg",
        durationMs: Date.now() - started,
      };
    }
  }

  const nodeRes = nodeFallbackSearch(resolvedRoot, trimmed, {
    caseSensitive: options.caseSensitive ?? false,
    regex: options.regex ?? false,
    limit,
  });
  return {
    query: trimmed,
    matches: nodeRes.matches,
    truncated: nodeRes.truncated,
    engine: "node",
    durationMs: Date.now() - started,
  };
}

function tryRipgrepSearch(
  resolvedRoot: string,
  query: string,
  opts: { readonly caseSensitive: boolean; readonly regex: boolean; readonly limit: number },
): Promise<{ readonly matches: CodeSearchMatch[]; readonly truncated: boolean } | null> {
  const args = [
    "--json",
    "--max-count",
    "12",
    "--max-columns",
    "240",
    "--max-columns-preview",
    "--max-filesize",
    "512K",
  ];
  for (const dir of IGNORED_DIRS) {
    args.push("--glob", `!${dir}/**`);
  }
  args.push(opts.caseSensitive ? "--case-sensitive" : "--ignore-case");
  if (!opts.regex) {
    args.push("--fixed-strings");
  }
  args.push("--", query, ".");

  return new Promise((resolve) => {
    const prepared = prepareCommandForSpawn("rg", args);
    execFile(
      prepared.command,
      prepared.args,
      {
        cwd: resolvedRoot,
        timeout: 10_000,
        maxBuffer: 4 * 1024 * 1024,
        windowsHide: prepared.windowsHide,
        ...(prepared.windowsVerbatimArguments ? { windowsVerbatimArguments: true } : {}),
      },
      (err, stdout) => {
        const code = (err as { code?: string | number } | null)?.code;
        if (code === "ENOENT") {
          resolve(null);
          return;
        }
        // rg exit code 1 means "no matches", 0 means "matches found"; >=2 means invalid regex or error
        if (err && code !== 1) {
          resolve(null);
          return;
        }
        const matches: CodeSearchMatch[] = [];
        let truncated = false;
        for (const rawLine of stdout.split("\n")) {
          const line = rawLine.trim();
          if (!line) continue;
          let parsed: {
            type?: string;
            data?: {
              path?: { text?: string };
              lines?: { text?: string };
              line_number?: number;
              submatches?: Array<{ match?: { text?: string }; start?: number }>;
            };
          };
          try {
            parsed = JSON.parse(line);
          } catch {
            continue;
          }
          if (parsed.type !== "match" || !parsed.data) continue;
          const relPath = (parsed.data.path?.text ?? "").replace(/\\/g, "/").replace(/^\.\//, "");
          const lineNum = parsed.data.line_number ?? 1;
          const lineText = (parsed.data.lines?.text ?? "").replace(/\r?\n$/, "");
          const first = parsed.data.submatches?.[0];
          const matchText = first?.match?.text ?? query;
          const column = (first?.start ?? 0) + 1;
          if (!relPath) continue;
          if (matches.length >= opts.limit) {
            truncated = true;
            break;
          }
          matches.push({
            relativePath: relPath,
            line: lineNum,
            column,
            lineText: lineText.slice(0, 240),
            matchText,
          });
        }
        resolve({ matches, truncated });
      },
    );
  });
}

function nodeFallbackSearch(
  resolvedRoot: string,
  query: string,
  opts: { readonly caseSensitive: boolean; readonly regex: boolean; readonly limit: number },
): { readonly matches: CodeSearchMatch[]; readonly truncated: boolean } {
  const MAX_FILE_BYTES = 512 * 1024;
  const MAX_FILES_SCANNED = 2500;
  const MAX_PER_FILE = 12;
  const deadline = Date.now() + NODE_SEARCH_BUDGET_MS;

  let regex: RegExp | null = null;
  if (opts.regex) {
    if (query.length > MAX_REGEX_QUERY_LEN) {
      return { matches: [], truncated: false };
    }
    try {
      regex = new RegExp(query, opts.caseSensitive ? "" : "i");
    } catch {
      return { matches: [], truncated: false };
    }
  }
  const needle = opts.caseSensitive ? query : query.toLowerCase();

  const matches: CodeSearchMatch[] = [];
  let truncated = false;
  let scannedFiles = 0;

  const walk = (dir: string, depth: number) => {
    if (depth > 12 || truncated || scannedFiles >= MAX_FILES_SCANNED) return;
    if (Date.now() > deadline) {
      truncated = true;
      return;
    }
    let dirents: fs.Dirent[];
    try {
      dirents = fs.readdirSync(dir, { withFileTypes: true });
    } catch {
      return;
    }
    dirents.sort((a, b) => a.name.localeCompare(b.name));
    for (const d of dirents) {
      if (truncated || scannedFiles >= MAX_FILES_SCANNED) return;
      if (IGNORED_DIRS.has(d.name)) continue;
      const full = path.join(dir, d.name);
      if (d.isDirectory()) {
        walk(full, depth + 1);
      } else if (d.isFile()) {
        scannedFiles++;
        let stat: fs.Stats;
        try {
          stat = fs.statSync(full);
        } catch {
          continue;
        }
        if (stat.size <= 0 || stat.size > MAX_FILE_BYTES) continue;
        let buf: Buffer;
        try {
          buf = fs.readFileSync(full);
        } catch {
          continue;
        }
        const sample = buf.subarray(0, Math.min(2048, buf.length));
        if (sample.includes(0)) continue;
        const text = buf.toString("utf8");
        const lines = text.split(/\r?\n/);
        const rel = path.relative(resolvedRoot, full).replace(/\\/g, "/");
        let fileHits = 0;
        for (let i = 0; i < lines.length; i++) {
          const lineText = lines[i] ?? "";
          let col = -1;
          let matchText = "";
          if (regex) {
            const m = regex.exec(lineText);
            if (m) {
              col = m.index;
              matchText = m[0];
            }
          } else {
            const hay = opts.caseSensitive ? lineText : lineText.toLowerCase();
            const idx = hay.indexOf(needle);
            if (idx >= 0) {
              col = idx;
              matchText = lineText.slice(idx, idx + query.length);
            }
          }
          if (col >= 0) {
            if (matches.length >= opts.limit) {
              truncated = true;
              return;
            }
            matches.push({
              relativePath: rel,
              line: i + 1,
              column: col + 1,
              lineText: lineText.slice(0, 240),
              matchText,
            });
            fileHits++;
            if (fileHits >= MAX_PER_FILE) break;
          }
        }
      }
    }
  };

  walk(resolvedRoot, 0);
  return { matches, truncated };
}

export function saveUploadedAttachment(input: {
  readonly uploadsDir: string;
  readonly name: string;
  readonly mimeType: string;
  readonly dataBase64: string;
}): AttachmentRef {
  // 解码前按 Base64 长度预拦截，避免超大请求瞬间撑爆内存
  const maxBase64Len = Math.ceil((MAX_ATTACHMENT_BYTES * 4) / 3) + 16;
  if (input.dataBase64.length > maxBase64Len) {
    throw new Error(`附件体积超过服务端上限（${Math.round(MAX_ATTACHMENT_BYTES / (1024 * 1024))} MB）`);
  }
  const buffer = Buffer.from(input.dataBase64, "base64");
  if (buffer.length > MAX_ATTACHMENT_BYTES) {
    throw new Error(`附件体积超过服务端上限（${Math.round(MAX_ATTACHMENT_BYTES / (1024 * 1024))} MB）`);
  }
  const id = crypto.randomUUID();
  const safeBase = path.basename(input.name).replace(/[^a-zA-Z0-9._\-\u4e00-\u9fa5]/g, "_") || "file";
  const dest = path.join(input.uploadsDir, `${id}-${safeBase}`);
  fs.writeFileSync(dest, buffer, { mode: 0o600 });
  return {
    id,
    name: input.name,
    mimeType: input.mimeType || "application/octet-stream",
    sizeBytes: buffer.length,
    path: dest,
  };
}
