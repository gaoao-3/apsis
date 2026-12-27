import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { KeyCodeDatabase } from "../db.ts";

test("db.updateProject renames project and updates default provider/model safely", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-proj-patch-"));
  const db = new KeyCodeDatabase(path.join(dir, "db.sqlite"));
  try {
    const created = db.upsertProject({
      name: "demo",
      rootPath: dir,
      defaultProvider: null,
      defaultModelId: null,
    });
    const renamed = db.updateProject(created.id, {
      name: "  Demo Portal  ",
      defaultProvider: "google",
      defaultModelId: "gemini-2.5-pro",
    });
    assert.ok(renamed);
    assert.equal(renamed!.name, "Demo Portal");
    assert.equal(renamed!.defaultProvider, "google");
    assert.equal(renamed!.defaultModelId, "gemini-2.5-pro");

    // Empty name rejected
    assert.equal(db.updateProject(created.id, { name: "   " }), null);
    // Missing id returns null
    assert.equal(db.updateProject("missing-id", { name: "Nope" }), null);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
