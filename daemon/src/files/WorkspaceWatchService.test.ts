import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { isNativeFsWatchAvailable } from "../native/nativeBridge.ts";
import { WorkspaceWatchService, type WorkspaceChangedPayload } from "./WorkspaceWatchService.ts";

test("WorkspaceWatchService shares one native watcher per workspace, broadcasts workspace.changed, and releases cleanly", async (t) => {
  if (!isNativeFsWatchAvailable()) {
    t.skip("native fs-watch addon not loaded (e.g. APSIS_DISABLE_NATIVE=1)");
    return;
  }

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-wswatch-"));
  const srcDir = path.join(tmpDir, "src");
  const gitDir = path.join(tmpDir, ".git");
  fs.mkdirSync(srcDir, { recursive: true });
  fs.mkdirSync(gitDir, { recursive: true });

  const threads = new Map<string, { readonly cwd: string; readonly worktreePath: string | null }>([
    ["th-1", { cwd: tmpDir, worktreePath: null }],
    ["th-2", { cwd: tmpDir, worktreePath: null }],
  ]);

  const received: Array<{ threadId: string; payload: WorkspaceChangedPayload }> = [];
  const svc = new WorkspaceWatchService({
    db: { getThreadSummary: (tid) => threads.get(tid) ?? null },
    eventBus: {
      broadcastThread: (threadId, event) => {
        if (event.type === "workspace.changed") {
          received.push({ threadId, payload: event.payload as WorkspaceChangedPayload });
        }
      },
    },
    debounceMs: 70,
    idleGraceMs: 40,
  });

  try {
    // Two threads on same workspace share exactly ONE OS watcher
    assert.equal(svc.retainThread("th-1"), true);
    assert.equal(svc.retainThread("th-1"), true);
    assert.equal(svc.retainThread("th-2"), true);
    assert.equal(svc.activeWatchCount(), 1);

    fs.writeFileSync(path.join(srcDir, "live.ts"), "export const v = 42;\n");
    fs.writeFileSync(path.join(gitDir, "HEAD"), "ref: refs/heads/main\n");

    const deadline = Date.now() + 3000;
    while (Date.now() < deadline) {
      const hasTh1 = received.some((r) => r.threadId === "th-1" && r.payload.paths.includes("src/live.ts"));
      const hasTh2 = received.some((r) => r.threadId === "th-2" && r.payload.paths.includes("src/live.ts"));
      const hasGit = received.some((r) => r.payload.gitChanged);
      if (hasTh1 && hasTh2 && hasGit) break;
      await new Promise((r) => setTimeout(r, 40));
    }

    assert.ok(received.some((r) => r.threadId === "th-1" && r.payload.paths.includes("src/live.ts")));
    assert.ok(received.some((r) => r.threadId === "th-2" && r.payload.paths.includes("src/live.ts")));
    assert.ok(received.some((r) => r.payload.gitChanged));

    // Reference-counted release: watcher stays alive until all subscribers leave + grace window
    svc.releaseThread("th-1");
    assert.equal(svc.activeWatchCount(), 1);
    svc.releaseThread("th-1");
    assert.equal(svc.activeWatchCount(), 1);
    svc.releaseThread("th-2");
    await new Promise((r) => setTimeout(r, 120));
    assert.equal(svc.activeWatchCount(), 0);
  } finally {
    svc.disposeAll();
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});
