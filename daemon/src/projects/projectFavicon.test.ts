import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import {
  clearProjectFaviconCache,
  hasProjectFavicon,
  MAX_PROJECT_FAVICON_BYTES,
  resolveProjectFavicon,
} from "./projectFavicon.ts";

function makeTempDir(prefix: string): string {
  return fs.mkdtempSync(path.join(os.tmpdir(), prefix));
}

test("projectFavicon prefers SVG/PNG over ICO and caches result", () => {
  clearProjectFaviconCache();
  const root = makeTempDir("apsis-fav-");
  try {
    fs.mkdirSync(path.join(root, "public"), { recursive: true });
    fs.writeFileSync(path.join(root, "public", "favicon.ico"), Buffer.from("ico-bytes"));
    fs.writeFileSync(path.join(root, "public", "favicon.png"), Buffer.from("png-bytes"));

    assert.equal(hasProjectFavicon(root), true);
    const resolved = resolveProjectFavicon(root);
    assert.ok(resolved);
    assert.equal(resolved.mimeType, "image/png");
    assert.equal(resolved.bytes.toString("utf8"), "png-bytes");
    assert.ok(resolved.etag.startsWith('"'));
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
  }
});

test("projectFavicon discovers icon from index.html link tag and blocks path traversal", () => {
  clearProjectFaviconCache();
  const root = makeTempDir("apsis-fav-html-");
  const outside = makeTempDir("apsis-fav-out-");
  try {
    fs.writeFileSync(path.join(outside, "secret.png"), Buffer.from("nope"));
    fs.mkdirSync(path.join(root, "static"), { recursive: true });
    fs.writeFileSync(path.join(root, "static", "brand.svg"), "<svg></svg>");
    fs.writeFileSync(
      path.join(root, "index.html"),
      `<head>
         <link rel="icon" href="../${path.basename(outside)}/secret.png" />
         <link rel="icon" href="./static/brand.svg?v=2" />
       </head>`,
    );

    const resolved = resolveProjectFavicon(root);
    assert.ok(resolved);
    assert.equal(resolved.mimeType, "image/svg+xml");
    assert.ok(resolved.filePath.endsWith(path.join("static", "brand.svg")));
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
    fs.rmSync(outside, { recursive: true, force: true });
  }
});

test("projectFavicon rejects oversized files and symlinks escaping root", () => {
  clearProjectFaviconCache();
  const root = makeTempDir("apsis-fav-guard-");
  const outside = makeTempDir("apsis-fav-escape-");
  try {
    const outsidePng = path.join(outside, "escape.png");
    fs.writeFileSync(outsidePng, Buffer.from("escape"));
    fs.symlinkSync(outsidePng, path.join(root, "favicon.png"));
    fs.writeFileSync(path.join(root, "icon.png"), Buffer.alloc(MAX_PROJECT_FAVICON_BYTES + 10, 1));

    assert.equal(hasProjectFavicon(root), false);
    assert.equal(resolveProjectFavicon(root), null);
  } finally {
    fs.rmSync(root, { recursive: true, force: true });
    fs.rmSync(outside, { recursive: true, force: true });
  }
});
