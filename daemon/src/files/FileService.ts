import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import type { AttachmentRef } from "../types.ts";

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
}

const IGNORED_DIRS = new Set([".git", "node_modules", ".gradle", "build", "dist", ".next"]);

export function resolveInsideRoot(root: string, relPath = ""): string | null {
  const resolvedRoot = path.resolve(root);
  const cleaned = relPath.replace(/^\/+/, "");
  const target = path.resolve(resolvedRoot, cleaned);
  const rel = path.relative(resolvedRoot, target);
  if (rel.startsWith("..") || path.isAbsolute(rel)) {
    return null;
  }
  return target;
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
      relativePath: path.relative(resolvedRoot, full),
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

  return {
    relativePath: path.relative(path.resolve(root), target),
    name: path.basename(target),
    isBinary,
    truncated,
    sizeBytes: stat.size,
    content: isBinary ? null : buf.toString("utf8"),
  };
}

export function searchWorkspaceFiles(root: string, query: string, limit = 30): string[] {
  const needle = query.trim().toLowerCase();
  const resolvedRoot = path.resolve(root);
  const matches: string[] = [];

  const walk = (dir: string, depth: number) => {
    if (depth > 6 || matches.length >= limit * 4) return;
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
        const rel = path.relative(resolvedRoot, full);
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

export function saveUploadedAttachment(input: {
  readonly uploadsDir: string;
  readonly name: string;
  readonly mimeType: string;
  readonly dataBase64: string;
}): AttachmentRef {
  const id = crypto.randomUUID();
  const safeBase = path.basename(input.name).replace(/[^a-zA-Z0-9._\-\u4e00-\u9fa5]/g, "_") || "file";
  const dest = path.join(input.uploadsDir, `${id}-${safeBase}`);
  const buffer = Buffer.from(input.dataBase64, "base64");
  fs.writeFileSync(dest, buffer);
  return {
    id,
    name: input.name,
    mimeType: input.mimeType || "application/octet-stream",
    sizeBytes: buffer.length,
    path: dest,
  };
}
