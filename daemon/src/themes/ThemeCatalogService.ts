import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import zlib from "node:zlib";

export const MAX_THEME_UPLOAD_BYTES = 32 * 1024 * 1024;
const MAX_ZIP_ENTRY_BYTES = 8 * 1024 * 1024;
const PNG_SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);
const ZIP_LOCAL_SIG = 0x04034b50;
const ZIP_CEN_SIG = 0x02014b50;
const ZIP_EOCD_SIG = 0x06054b50;

export interface HostThemePackEntry {
  readonly id: string;
  readonly fileName: string;
  readonly name: string;
  readonly englishName: string;
  readonly author: string;
  readonly layoutArchetype: string;
  readonly suggestedMode: string;
  readonly isDualMode: boolean;
  readonly isPolyglotPng: boolean;
  readonly hasBubbleCrest: boolean;
  readonly hasLayoutDsl: boolean;
  readonly hasWatermark: boolean;
  readonly schemaVersion: number;
  readonly iconCount: number;
  readonly atmosphere: string;
  readonly paletteSwatches: readonly string[];
  readonly darkPaletteSwatches: readonly string[];
  readonly fileSize: number;
  readonly updatedAt: string;
  readonly coverUrl: string;
  readonly darkCoverUrl: string;
  readonly downloadUrl: string;
}

interface ParsedZipEntry {
  readonly name: string;
  readonly compressionMethod: number;
  readonly compressedSize: number;
  readonly uncompressedSize: number;
  readonly localHeaderOffset: number;
}

export function defaultThemesDir(dataDir?: string): string {
  const envDir = process.env.APSIS_THEMES_DIR?.trim() || process.env.KEYCODE_THEMES_DIR?.trim();
  if (envDir) return path.resolve(envDir);
  const customDataDir = dataDir?.trim() || process.env.APSIS_HOME?.trim() || process.env.KEYCODE_HOME?.trim();
  if (customDataDir) return path.join(path.resolve(customDataDir), "themes");
  return path.join(os.homedir(), ".keycode", "themes");
}

export function sanitizeThemeFileName(raw: string): string | null {
  const base = path.basename(raw.trim());
  if (!base || base === "." || base === "..") return null;
  if (base.includes("/") || base.includes("\\") || base.includes("\0")) return null;
  const lower = base.toLowerCase();
  if (!lower.endsWith(".zip") && !lower.endsWith(".png")) return null;
  if (base.length > 180) return null;
  return base;
}

/**
 * 定位标准 ZIP 或图种卡 PNG 内嵌 ZIP 的起始字节偏移；找不到则返回 -1。
 */
export function findEmbeddedZipOffset(buf: Buffer): number {
  if (buf.length < 22) return -1;
  if (buf.readUInt32LE(0) === ZIP_LOCAL_SIG) return 0;
  // 若是 PNG，则从 IEND 之后寻找内嵌 ZIP 头
  if (buf.length >= 8 && buf.subarray(0, 8).equals(PNG_SIGNATURE)) {
    const sig = Buffer.from([0x50, 0x4b, 0x03, 0x04]);
    let pos = 8;
    while (pos < buf.length - 4) {
      const idx = buf.indexOf(sig, pos);
      if (idx < 0) return -1;
      // 校验压缩方法合理（0=STORE 或 8=DEFLATE）且文件名长度合理
      if (idx + 30 <= buf.length) {
        const method = buf.readUInt16LE(idx + 8);
        const nameLen = buf.readUInt16LE(idx + 26);
        if ((method === 0 || method === 8) && nameLen > 0 && nameLen < 260) {
          return idx;
        }
      }
      pos = idx + 4;
    }
  }
  return -1;
}

function listZipEntries(buf: Buffer, zipBaseOffset: number): ParsedZipEntry[] {
  // 从末尾向前查找 EOCD（最多 64KB 注释区）
  const minPos = Math.max(zipBaseOffset, buf.length - 65557);
  let eocdPos = -1;
  for (let i = buf.length - 22; i >= minPos; i--) {
    if (buf.readUInt32LE(i) === ZIP_EOCD_SIG) {
      eocdPos = i;
      break;
    }
  }
  if (eocdPos < 0) return [];

  const totalEntries = buf.readUInt16LE(eocdPos + 10);
  const cdOffsetRaw = buf.readUInt32LE(eocdPos + 16);
  // 兼容相对 zipBaseOffset 或相对文件起点的中央目录偏移
  const cdOffset =
    cdOffsetRaw + zipBaseOffset + 4 <= buf.length &&
    buf.readUInt32LE(cdOffsetRaw + zipBaseOffset) === ZIP_CEN_SIG
      ? cdOffsetRaw + zipBaseOffset
      : cdOffsetRaw + 4 <= buf.length && buf.readUInt32LE(cdOffsetRaw) === ZIP_CEN_SIG
        ? cdOffsetRaw
        : -1;
  if (cdOffset < 0) return [];

  const entries: ParsedZipEntry[] = [];
  let cursor = cdOffset;
  for (let idx = 0; idx < totalEntries && cursor + 46 <= buf.length; idx++) {
    if (buf.readUInt32LE(cursor) !== ZIP_CEN_SIG) break;
    const compressionMethod = buf.readUInt16LE(cursor + 10);
    const compressedSize = buf.readUInt32LE(cursor + 20);
    const uncompressedSize = buf.readUInt32LE(cursor + 24);
    const nameLen = buf.readUInt16LE(cursor + 28);
    const extraLen = buf.readUInt16LE(cursor + 30);
    const commentLen = buf.readUInt16LE(cursor + 32);
    const localHeaderOffset = buf.readUInt32LE(cursor + 42);
    const nameStart = cursor + 46;
    if (nameStart + nameLen > buf.length) break;
    const name = buf.subarray(nameStart, nameStart + nameLen).toString("utf8").replace(/\\/g, "/");
    entries.push({
      name,
      compressionMethod,
      compressedSize,
      uncompressedSize,
      localHeaderOffset,
    });
    cursor = nameStart + nameLen + extraLen + commentLen;
  }
  return entries;
}

function readZipEntryBytes(buf: Buffer, zipBaseOffset: number, entry: ParsedZipEntry): Buffer | null {
  if (entry.uncompressedSize > MAX_ZIP_ENTRY_BYTES || entry.compressedSize > MAX_ZIP_ENTRY_BYTES) {
    return null;
  }
  const offsetWithBase = zipBaseOffset + entry.localHeaderOffset;
  const localPos =
    offsetWithBase + 30 <= buf.length && buf.readUInt32LE(offsetWithBase) === ZIP_LOCAL_SIG
      ? offsetWithBase
      : entry.localHeaderOffset + 30 <= buf.length && buf.readUInt32LE(entry.localHeaderOffset) === ZIP_LOCAL_SIG
        ? entry.localHeaderOffset
        : -1;
  if (localPos < 0) return null;

  const nameLen = buf.readUInt16LE(localPos + 26);
  const extraLen = buf.readUInt16LE(localPos + 28);
  const dataStart = localPos + 30 + nameLen + extraLen;
  const dataEnd = dataStart + entry.compressedSize;
  if (dataEnd > buf.length) return null;

  const compressed = buf.subarray(dataStart, dataEnd);
  if (entry.compressionMethod === 0) return Buffer.from(compressed);
  if (entry.compressionMethod === 8) {
    try {
      return zlib.inflateRawSync(compressed, { maxOutputLength: MAX_ZIP_ENTRY_BYTES });
    } catch {
      return null;
    }
  }
  return null;
}

function normalizeEntryRelPath(raw: string, rootPrefix: string): string {
  const clean = raw.replace(/^\/+/, "");
  if (rootPrefix && clean.startsWith(rootPrefix)) {
    return clean.slice(rootPrefix.length);
  }
  return clean;
}

function extractPaletteSwatches(pal: Record<string, unknown> | undefined): string[] {
  if (!pal || typeof pal !== "object") return [];
  const pick = (keys: string[]): string | null => {
    for (const k of keys) {
      const v = pal[k];
      if (typeof v === "string" && /^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/.test(v.trim())) {
        return v.trim();
      }
    }
    return null;
  };
  return [
    pick(["canvas", "background", "bg"]),
    pick(["accent", "primary"]),
    pick(["userBg", "accent2", "secondary", "card"]),
  ].filter((x): x is string => x !== null);
}

export function inspectThemeArchiveBuffer(
  buf: Buffer,
  fileName: string,
  stat: { size: number; mtime: Date },
): {
  readonly entry: HostThemePackEntry;
  readonly coverCandidates: { light: string[]; dark: string[] };
  readonly rootPrefix: string;
  readonly zipOffset: number;
  readonly entries: ParsedZipEntry[];
} | null {
  const zipOffset = findEmbeddedZipOffset(buf);
  if (zipOffset < 0) return null;
  const entries = listZipEntries(buf, zipOffset);
  if (entries.length === 0) return null;

  const manifestEntry =
    entries.find((e) => e.name === "manifest.json") ??
    entries.find((e) => /^[^/]+\/manifest\.json$/.test(e.name));
  if (!manifestEntry) return null;

  const rootPrefix = manifestEntry.name.includes("/")
    ? manifestEntry.name.slice(0, manifestEntry.name.lastIndexOf("/") + 1)
    : "";

  const manifestBytes = readZipEntryBytes(buf, zipOffset, manifestEntry);
  if (!manifestBytes) return null;

  let raw: Record<string, unknown>;
  try {
    raw = JSON.parse(manifestBytes.toString("utf8")) as Record<string, unknown>;
  } catch {
    return null;
  }

  const fallbackId = fileName.replace(/\.(apsis-theme\.zip|zip|png)$/i, "");
  const id = typeof raw.id === "string" && raw.id.trim() ? raw.id.trim() : fallbackId;
  const name = typeof raw.name === "string" && raw.name.trim() ? raw.name.trim() : id;
  const englishName = typeof raw.englishName === "string" ? raw.englishName.trim() : "";
  const author = typeof raw.author === "string" && raw.author.trim() ? raw.author.trim() : "Local";
  const layoutArchetype =
    typeof raw.layoutArchetype === "string" && raw.layoutArchetype.trim()
      ? raw.layoutArchetype.trim().toUpperCase()
      : "FOLIO_STAGE";
  const suggestedMode =
    typeof raw.suggestedMode === "string" && raw.suggestedMode.trim()
      ? raw.suggestedMode.trim().toUpperCase()
      : "";

  const pal = raw.palette as Record<string, unknown> | undefined;
  const darkPal = raw.darkPalette as Record<string, unknown> | undefined;
  const assets = (raw.assets as Record<string, unknown> | undefined) ?? {};
  const darkAssets = (raw.darkAssets as Record<string, unknown> | undefined) ?? {};
  const icons = (raw.icons as Record<string, unknown> | undefined) ?? {};
  const darkIcons = (raw.darkIcons as Record<string, unknown> | undefined) ?? {};
  const env = (raw.environment as Record<string, unknown> | undefined) ?? {};

  const paletteSwatches = extractPaletteSwatches(pal);
  const darkPaletteSwatches = extractPaletteSwatches(darkPal);
  const isDualMode =
    suggestedMode === "SYSTEM" ||
    darkPaletteSwatches.length > 0 ||
    Object.keys(darkAssets).length > 0 ||
    Object.keys(darkIcons).length > 0;

  const relNames = new Set(entries.map((e) => normalizeEntryRelPath(e.name, rootPrefix)));
  const hasLayoutDsl = relNames.has("layout.json");
  const hasWatermark =
    typeof assets.chatFg === "string" ||
    typeof darkAssets.chatFg === "string" ||
    relNames.has("chat_fg.png") ||
    relNames.has("chat_fg.webp") ||
    relNames.has("dark/chat_fg.png") ||
    relNames.has("dark/chat_fg.webp");
  const rawSchemaVersion =
    typeof raw.schemaVersion === "number" && Number.isFinite(raw.schemaVersion)
      ? Math.round(raw.schemaVersion)
      : 3;
  const schemaVersion = hasLayoutDsl ? Math.max(4, rawSchemaVersion) : rawSchemaVersion;
  const hasBubbleCrest =
    typeof assets.bubbleCrest === "string" ||
    typeof darkAssets.bubbleCrest === "string" ||
    relNames.has("bubble_crest.svg") ||
    relNames.has("bubble_crest.png") ||
    relNames.has("dark/bubble_crest.svg");

  const iconSlotKeys = [
    "menu", "workspace", "host", "plus", "send", "stop",
    "mic", "newChat", "folder", "search", "terminal", "settings",
  ];
  const iconCount = iconSlotKeys.filter((k) => typeof icons[k] === "string" || typeof darkIcons[k] === "string").length;
  const atmosphere =
    typeof env.atmosphere === "string" && env.atmosphere.trim()
      ? env.atmosphere.trim().toUpperCase()
      : typeof env.darkAtmosphere === "string"
        ? env.darkAtmosphere.trim().toUpperCase()
        : "";

  const encoded = encodeURIComponent(fileName);
  const lightCoverCandidates = [
    typeof assets.homeBg === "string" ? assets.homeBg : null,
    typeof assets.chatBg === "string" ? assets.chatBg : null,
    typeof assets.aiAvatar === "string" ? assets.aiAvatar : null,
    "home_bg.webp", "assets/home_bg.webp", "home_bg.png", "chat_bg.webp", "ai_avatar.webp",
  ].filter((x): x is string => Boolean(x));

  const darkCoverCandidates = [
    typeof darkAssets.homeBg === "string" ? darkAssets.homeBg : null,
    typeof darkAssets.chatBg === "string" ? darkAssets.chatBg : null,
    typeof darkAssets.aiAvatar === "string" ? darkAssets.aiAvatar : null,
    "dark/home_bg.webp", "assets/dark/home_bg.webp", "dark/chat_bg.webp",
    ...lightCoverCandidates,
  ].filter((x): x is string => Boolean(x));

  return {
    entry: {
      id,
      fileName,
      name,
      englishName,
      author,
      layoutArchetype,
      suggestedMode,
      isDualMode,
      isPolyglotPng: zipOffset > 0,
      hasBubbleCrest,
      hasLayoutDsl,
      hasWatermark,
      schemaVersion,
      iconCount,
      atmosphere,
      paletteSwatches,
      darkPaletteSwatches,
      fileSize: stat.size,
      updatedAt: stat.mtime.toISOString(),
      coverUrl: `/api/themes/${encoded}/cover`,
      darkCoverUrl: `/api/themes/${encoded}/cover?dark=1`,
      downloadUrl: `/api/themes/${encoded}/download`,
    },
    coverCandidates: { light: lightCoverCandidates, dark: darkCoverCandidates },
    rootPrefix,
    zipOffset,
    entries,
  };
}

export class ThemeCatalogService {
  private readonly dir: string;

  constructor(dir: string = defaultThemesDir()) {
    this.dir = path.resolve(dir);
  }

  getDirectory(): string {
    return this.dir;
  }

  private ensureDir(): void {
    if (!fs.existsSync(this.dir)) {
      fs.mkdirSync(this.dir, { recursive: true });
    }
  }

  private resolveSafePath(rawFileName: string): { fileName: string; fullPath: string } | null {
    const safe = sanitizeThemeFileName(rawFileName);
    if (!safe) return null;
    const fullPath = path.resolve(this.dir, safe);
    if (!fullPath.startsWith(this.dir + path.sep)) return null;
    return { fileName: safe, fullPath };
  }

  listThemes(): { readonly dir: string; readonly themes: readonly HostThemePackEntry[] } {
    this.ensureDir();
    const names = fs.readdirSync(this.dir);
    const themes: HostThemePackEntry[] = [];

    for (const rawName of names) {
      const resolved = this.resolveSafePath(rawName);
      if (!resolved) continue;
      let stat: fs.Stats;
      try {
        stat = fs.statSync(resolved.fullPath);
      } catch {
        continue;
      }
      if (!stat.isFile() || stat.size <= 0 || stat.size > MAX_THEME_UPLOAD_BYTES) continue;
      try {
        const buf = fs.readFileSync(resolved.fullPath);
        const inspected = inspectThemeArchiveBuffer(buf, resolved.fileName, stat);
        if (inspected) themes.push(inspected.entry);
      } catch {
        // 忽略损坏或非主题包的杂项文件
      }
    }

    themes.sort((a, b) => b.updatedAt.localeCompare(a.updatedAt));
    return { dir: this.dir, themes };
  }

  readThemeCover(rawFileName: string, dark: boolean): { bytes: Buffer; contentType: string } | null {
    const resolved = this.resolveSafePath(rawFileName);
    if (!resolved || !fs.existsSync(resolved.fullPath)) return null;
    const stat = fs.statSync(resolved.fullPath);
    if (!stat.isFile() || stat.size > MAX_THEME_UPLOAD_BYTES) return null;
    const buf = fs.readFileSync(resolved.fullPath);
    const inspected = inspectThemeArchiveBuffer(buf, resolved.fileName, stat);
    if (!inspected) return null;

    const candidates = dark ? inspected.coverCandidates.dark : inspected.coverCandidates.light;
    for (const rel of candidates) {
      const norm = rel.replace(/^\/+/, "");
      const target = inspected.entries.find(
        (e) => normalizeEntryRelPath(e.name, inspected.rootPrefix) === norm,
      );
      if (!target) continue;
      const bytes = readZipEntryBytes(buf, inspected.zipOffset, target);
      if (bytes && bytes.length > 0) {
        const lower = norm.toLowerCase();
        const contentType = lower.endsWith(".png")
          ? "image/png"
          : lower.endsWith(".jpg") || lower.endsWith(".jpeg")
            ? "image/jpeg"
            : "image/webp";
        return { bytes, contentType };
      }
    }
    return null;
  }

  readThemeArchive(rawFileName: string): { fileName: string; bytes: Buffer; contentType: string } | null {
    const resolved = this.resolveSafePath(rawFileName);
    if (!resolved || !fs.existsSync(resolved.fullPath)) return null;
    const stat = fs.statSync(resolved.fullPath);
    if (!stat.isFile() || stat.size > MAX_THEME_UPLOAD_BYTES) return null;
    const bytes = fs.readFileSync(resolved.fullPath);
    const contentType = resolved.fileName.toLowerCase().endsWith(".png")
      ? "image/png"
      : "application/zip";
    return { fileName: resolved.fileName, bytes, contentType };
  }

  saveUploadedThemePack(rawFileName: string, bytes: Buffer): HostThemePackEntry {
    if (bytes.length === 0) {
      throw new Error("主题包文件为空");
    }
    if (bytes.length > MAX_THEME_UPLOAD_BYTES) {
      throw new Error("主题包体积超过 32 MB 上限");
    }
    const safeName = sanitizeThemeFileName(rawFileName) ?? `theme-${Date.now()}.apsis-theme.zip`;
    const now = new Date();
    const inspected = inspectThemeArchiveBuffer(bytes, safeName, { size: bytes.length, mtime: now });
    if (!inspected) {
      throw new Error("无效的 Apsis 主题包（未检测到合法 ZIP / 图种及 manifest.json）");
    }
    this.ensureDir();
    const resolved = this.resolveSafePath(safeName);
    if (!resolved) {
      throw new Error("非法主题包文件名");
    }
    const tmpPath = `${resolved.fullPath}.tmp-${process.pid}-${Date.now()}`;
    fs.writeFileSync(tmpPath, bytes);
    fs.renameSync(tmpPath, resolved.fullPath);
    const stat = fs.statSync(resolved.fullPath);
    return inspectThemeArchiveBuffer(bytes, resolved.fileName, stat)!.entry;
  }

  deleteThemePack(rawFileName: string): boolean {
    const resolved = this.resolveSafePath(rawFileName);
    if (!resolved || !fs.existsSync(resolved.fullPath)) return false;
    fs.unlinkSync(resolved.fullPath);
    return true;
  }
}
