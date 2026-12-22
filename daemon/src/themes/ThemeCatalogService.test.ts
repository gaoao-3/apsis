import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import zlib from "node:zlib";
import {
  ThemeCatalogService,
  defaultThemesDir,
  findEmbeddedZipOffset,
  sanitizeThemeFileName,
} from "./ThemeCatalogService.ts";

function buildStoredZip(files: Record<string, Buffer>): Buffer {
  const localParts: Buffer[] = [];
  const centralParts: Buffer[] = [];
  let offset = 0;

  for (const [name, content] of Object.entries(files)) {
    const nameBuf = Buffer.from(name, "utf8");
    const compressed = zlib.deflateRawSync(content);
    const local = Buffer.alloc(30 + nameBuf.length);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(20, 4);
    local.writeUInt16LE(0, 6);
    local.writeUInt16LE(8, 8); // DEFLATE
    local.writeUInt32LE(0, 14);
    local.writeUInt32LE(compressed.length, 18);
    local.writeUInt32LE(content.length, 22);
    local.writeUInt16LE(nameBuf.length, 26);
    local.writeUInt16LE(0, 28);
    nameBuf.copy(local, 30);

    const central = Buffer.alloc(46 + nameBuf.length);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(20, 6);
    central.writeUInt16LE(0, 8);
    central.writeUInt16LE(8, 10);
    central.writeUInt32LE(0, 16);
    central.writeUInt32LE(compressed.length, 20);
    central.writeUInt32LE(content.length, 24);
    central.writeUInt16LE(nameBuf.length, 28);
    central.writeUInt16LE(0, 30);
    central.writeUInt16LE(0, 32);
    central.writeUInt32LE(offset, 42);
    nameBuf.copy(central, 46);

    localParts.push(local, compressed);
    centralParts.push(central);
    offset += local.length + compressed.length;
  }

  const centralBuf = Buffer.concat(centralParts);
  const eocd = Buffer.alloc(22);
  eocd.writeUInt32LE(0x06054b50, 0);
  eocd.writeUInt16LE(Object.keys(files).length, 8);
  eocd.writeUInt16LE(Object.keys(files).length, 10);
  eocd.writeUInt32LE(centralBuf.length, 12);
  eocd.writeUInt32LE(offset, 16);
  return Buffer.concat([...localParts, centralBuf, eocd]);
}

test("ThemeCatalogService lists, extracts covers, uploads and rejects traversal", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-themes-test-"));
  try {
    const svc = new ThemeCatalogService(tmpDir);

    assert.equal(sanitizeThemeFileName("../evil.zip"), "evil.zip");
    assert.equal(sanitizeThemeFileName("bad.txt"), null);
    assert.equal(sanitizeThemeFileName("ok.apsis-theme.zip"), "ok.apsis-theme.zip");

    const manifest = {
      schemaVersion: 3,
      id: "demo-dual",
      name: "演示昼夜主题",
      author: "Tester",
      layoutArchetype: "ORBIT_FLOAT",
      suggestedMode: "SYSTEM",
      palette: { canvas: "#F7F5FC", accent: "#7C6DF2", userBg: "#6B7AF2" },
      darkPalette: { canvas: "#0B101B", accent: "#E8B954", userBg: "#1C2E4A" },
      assets: { homeBg: "home_bg.webp", bubbleCrest: "bubble_crest.svg" },
      darkAssets: { homeBg: "dark/home_bg.webp" },
      icons: { menu: "icons/menu.svg", send: "icons/send.svg" },
    };
    const lightCover = Buffer.from("RIFF0000WEBPLIGHT");
    const darkCover = Buffer.from("RIFF0000WEBPDARK");
    const zipBytes = buildStoredZip({
      "manifest.json": Buffer.from(JSON.stringify(manifest), "utf8"),
      "layout.json": Buffer.from(JSON.stringify({ schemaVersion: 4, chat: { watermark: { enabled: true } } }), "utf8"),
      "home_bg.webp": lightCover,
      "dark/home_bg.webp": darkCover,
      "chat_fg.png": Buffer.from("PNGWATERMARK"),
      "bubble_crest.svg": Buffer.from("<svg xmlns='http://www.w3.org/2000/svg'/>"),
    });

    const uploaded = svc.saveUploadedThemePack("demo-dual.apsis-theme.zip", zipBytes);
    assert.equal(uploaded.id, "demo-dual");
    assert.equal(uploaded.name, "演示昼夜主题");
    assert.equal(uploaded.layoutArchetype, "ORBIT_FLOAT");
    assert.equal(uploaded.isDualMode, true);
    assert.equal(uploaded.hasBubbleCrest, true);
    assert.equal(uploaded.hasLayoutDsl, true);
    assert.equal(uploaded.hasWatermark, true);
    assert.equal(uploaded.schemaVersion, 4);
    assert.equal(uploaded.iconCount, 2);
    assert.equal(uploaded.isPolyglotPng, false);
    assert.deepEqual(uploaded.paletteSwatches, ["#F7F5FC", "#7C6DF2", "#6B7AF2"]);

    // Polyglot PNG 图种卡支持
    const pngHeader = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x00]);
    const polyglot = Buffer.concat([pngHeader, zipBytes]);
    assert.equal(findEmbeddedZipOffset(polyglot), pngHeader.length);
    const polyUploaded = svc.saveUploadedThemePack("demo-card.png", polyglot);
    assert.equal(polyUploaded.isPolyglotPng, true);

    const listed = svc.listThemes();
    assert.equal(listed.themes.length, 2);

    const coverL = svc.readThemeCover("demo-dual.apsis-theme.zip", false);
    const coverD = svc.readThemeCover("demo-dual.apsis-theme.zip", true);
    assert.equal(coverL?.contentType, "image/webp");
    assert.deepEqual(coverL?.bytes, lightCover);
    assert.deepEqual(coverD?.bytes, darkCover);

    assert.throws(() => svc.saveUploadedThemePack("invalid.zip", Buffer.from("not a zip")), /无效的 Apsis 主题包/);
    assert.equal(svc.deleteThemePack("demo-card.png"), true);
    assert.equal(svc.listThemes().themes.length, 1);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("defaultThemesDir respects KEYCODE_THEMES_DIR > dataDir > KEYCODE_HOME > ~/.keycode/themes", () => {
  const prevThemes = process.env.KEYCODE_THEMES_DIR;
  const prevHome = process.env.KEYCODE_HOME;
  try {
    delete process.env.KEYCODE_THEMES_DIR;
    delete process.env.KEYCODE_HOME;
    assert.equal(defaultThemesDir(), path.join(os.homedir(), ".keycode", "themes"));

    process.env.KEYCODE_HOME = "/tmp/apsis-custom-home";
    assert.equal(defaultThemesDir(), path.join(path.resolve("/tmp/apsis-custom-home"), "themes"));
    assert.equal(
      defaultThemesDir("/tmp/apsis-explicit-data"),
      path.join(path.resolve("/tmp/apsis-explicit-data"), "themes"),
    );

    process.env.KEYCODE_THEMES_DIR = "/tmp/apsis-explicit-themes";
    assert.equal(
      defaultThemesDir("/tmp/apsis-explicit-data"),
      path.resolve("/tmp/apsis-explicit-themes"),
    );
  } finally {
    if (prevThemes === undefined) delete process.env.KEYCODE_THEMES_DIR;
    else process.env.KEYCODE_THEMES_DIR = prevThemes;
    if (prevHome === undefined) delete process.env.KEYCODE_HOME;
    else process.env.KEYCODE_HOME = prevHome;
  }
});
