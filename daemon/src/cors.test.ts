import assert from "node:assert/strict";
import test from "node:test";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { KeyCodeDatabase } from "./db.ts";
import { createApiRouter } from "./routes.ts";
import type { AppContext } from "./routes.ts";

function makeTempRouter() {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-cors-test-"));
  const dbPath = path.join(tmpDir, "daemon.db");
  const db = new KeyCodeDatabase(dbPath);
  const ctx = {
    environmentId: "env-cors-test",
    config: { port: 3888, host: "127.0.0.1", dataDir: tmpDir },
    db,
    engines: {} as AppContext["engines"],
    wsHub: { broadcast: () => {} } as unknown as AppContext["wsHub"],
  } as unknown as AppContext;
  const app = createApiRouter(ctx);
  return {
    app,
    cleanup: () => {
      fs.rmSync(tmpDir, { recursive: true, force: true });
    },
  };
}

test("Multi-host CORS responds to OPTIONS preflight including Authorization and Private Network Access", async () => {
  const { app, cleanup } = makeTempRouter();
  try {
    const res = await app.request("/api/bootstrap", {
      method: "OPTIONS",
      headers: {
        Origin: "http://192.168.1.10:3888",
        "Access-Control-Request-Method": "GET",
        "Access-Control-Request-Headers": "authorization, content-type",
        "Access-Control-Request-Private-Network": "true",
      },
    });
    assert.equal(res.status, 204);
    assert.equal(res.headers.get("access-control-allow-origin"), "http://192.168.1.10:3888");
    assert.match(res.headers.get("access-control-allow-headers") ?? "", /Authorization/i);
    assert.match(res.headers.get("access-control-allow-methods") ?? "", /PATCH/i);
    assert.equal(res.headers.get("access-control-allow-private-network"), "true");
  } finally {
    cleanup();
  }
});

test("Multi-host CORS sets Access-Control-Allow-Origin on /health GET responses", async () => {
  const { app, cleanup } = makeTempRouter();
  try {
    const res = await app.request("/health", {
      method: "GET",
      headers: {
        Origin: "http://localhost:5173",
      },
    });
    assert.equal(res.status, 200);
    assert.equal(res.headers.get("access-control-allow-origin"), "http://localhost:5173");
    assert.equal(res.headers.get("vary"), "Origin");
    const body = (await res.json()) as { ok: boolean; environmentId: string };
    assert.equal(body.ok, true);
    assert.equal(body.environmentId, "env-cors-test");
  } finally {
    cleanup();
  }
});
