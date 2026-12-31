import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { Hono } from "hono";
import { registerWebStaticRoutes, resolveWebStaticFile } from "./webStatic.ts";

function makeTempDist(): string {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-web-static-"));
  fs.mkdirSync(path.join(dir, "assets"), { recursive: true });
  fs.writeFileSync(path.join(dir, "index.html"), "<!doctype html><html><body>Apsis Web</body></html>");
  fs.writeFileSync(path.join(dir, "assets", "app-abc123.js"), "console.log('apsis');");
  fs.writeFileSync(path.join(dir, "apsis-icon.svg"), "<svg></svg>");
  return dir;
}

test("resolveWebStaticFile serves assets with immutable cache and blocks traversal & api routes", () => {
  const dir = makeTempDist();
  try {
    const asset = resolveWebStaticFile(dir, "/assets/app-abc123.js");
    assert.ok(asset);
    assert.equal(asset.contentType, "application/javascript; charset=utf-8");
    assert.equal(asset.cacheControl, "public, max-age=31536000, immutable");
    assert.equal(asset.isFallbackHtml, false);

    const spa = resolveWebStaticFile(dir, "/threads/th_123");
    assert.ok(spa);
    assert.equal(spa.isFallbackHtml, true);
    assert.equal(spa.cacheControl, "no-cache");

    assert.equal(resolveWebStaticFile(dir, "/api/bootstrap"), null);
    assert.equal(resolveWebStaticFile(dir, "/ws"), null);
    assert.equal(resolveWebStaticFile(dir, "/health"), null);
    assert.equal(resolveWebStaticFile(dir, "/assets/missing.js"), null);
    assert.equal(resolveWebStaticFile(dir, "/../../etc/passwd"), null);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("registerWebStaticRoutes falls back to index.html for SPA routes while leaving API untouched", async () => {
  const dir = makeTempDist();
  try {
    const app = new Hono();
    app.get("/api/ping", (c) => c.json({ ok: true }));
    registerWebStaticRoutes(app, dir);

    const apiRes = await app.request("http://localhost/api/ping");
    assert.equal(apiRes.status, 200);
    assert.deepEqual(await apiRes.json(), { ok: true });

    const rootRes = await app.request("http://localhost/");
    assert.equal(rootRes.status, 200);
    assert.match(await rootRes.text(), /Apsis Web/);

    const spaRes = await app.request("http://localhost/usage");
    assert.equal(spaRes.status, 200);
    assert.match(await spaRes.text(), /Apsis Web/);

    const svgRes = await app.request("http://localhost/apsis-icon.svg");
    assert.equal(svgRes.status, 200);
    assert.equal(svgRes.headers.get("content-type"), "image/svg+xml");

    const missingApi = await app.request("http://localhost/api/nonexistent");
    assert.equal(missingApi.status, 404);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
