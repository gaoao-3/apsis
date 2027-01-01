import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { generateAccessToken, sha256 } from "../auth.ts";
import { KeyCodeDatabase } from "../db.ts";
import { createApiRouter, type AppContext } from "../routes.ts";
import { DeviceJoinService } from "./deviceJoinService.ts";

function makeTempEnv() {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-join-test-"));
  const db = new KeyCodeDatabase(path.join(tmpDir, "daemon.db"));
  const adminToken = generateAccessToken();
  db.registerDevice("dev-admin", "Pixel 9 Pro", sha256(adminToken));
  const broadcasts: Array<{ type: string; payload: unknown }> = [];
  const deviceJoin = new DeviceJoinService();

  const ctx = {
    environmentId: "env-join-test",
    config: { port: 3888, host: "127.0.0.1", dataDir: tmpDir, worktreesDir: path.join(tmpDir, "wt") },
    db,
    deviceJoin,
    engines: {} as AppContext["engines"],
    wsHub: {
      broadcastAll: (ev: { type: string; payload: unknown }) => broadcasts.push(ev),
    } as unknown as AppContext["wsHub"],
  } as unknown as AppContext;

  const app = createApiRouter(ctx);
  return {
    app,
    db,
    adminToken,
    deviceJoin,
    broadcasts,
    cleanup: () => fs.rmSync(tmpDir, { recursive: true, force: true }),
  };
}

test("DeviceJoinService enforces timing-safe pollSecret, one-time token pickup, and denial", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-join-unit-"));
  try {
    const db = new KeyCodeDatabase(path.join(tmpDir, "db.sqlite"));
    const svc = new DeviceJoinService({ ttlMs: 60_000, maxPending: 2 });

    const { request, pollSecret } = svc.createRequest({
      deviceLabel: "iPad Safari",
      clientPlatform: "iPadOS Web",
      remoteIp: "192.168.1.50",
    });
    assert.match(request.verificationCode, /^\d{3}-\d{3}$/);
    assert.equal(svc.listPending().length, 1);

    // Wrong secret rejected
    assert.equal(svc.pollRequest(request.id, "wrong-secret"), null);

    // Pending poll succeeds
    assert.equal(svc.pollRequest(request.id, pollSecret)?.status, "pending");

    // Approve issues device token
    const approved = svc.approveRequest(db, request.id, { approverLabel: "Pixel 9" });
    assert.equal(approved.status, "approved");
    assert.equal(svc.listPending().length, 0);

    // First poll receives token
    const picked = svc.pollRequest(request.id, pollSecret);
    assert.equal(picked?.status, "approved");
    assert.ok(picked?.accessToken?.startsWith("kc_"));
    assert.ok(db.findDeviceByTokenHash(sha256(picked!.accessToken!)));

    // Second poll MUST NOT replay token
    const replay = svc.pollRequest(request.id, pollSecret);
    assert.equal(replay?.status, "expired");
    assert.equal(replay?.accessToken, undefined);

    // Denial flow
    const req2 = svc.createRequest({ deviceLabel: "Unknown Browser", remoteIp: "10.0.0.9" });
    svc.denyRequest(req2.request.id, { approverLabel: "Pixel 9" });
    assert.equal(svc.pollRequest(req2.request.id, req2.pollSecret)?.status, "denied");
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("Trusted device approval & revocation REST flow works end-to-end with WS broadcast", async () => {
  const { app, adminToken, broadcasts, cleanup } = makeTempEnv();
  try {
    // 1. Unauthenticated new device requests join
    const createRes = await app.request("/api/pair/request", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ deviceLabel: "MacBook Chrome", clientPlatform: "macOS · Chrome" }),
    });
    assert.equal(createRes.status, 201);
    const created = (await createRes.json()) as {
      request: { id: string; verificationCode: string };
      pollSecret: string;
      environmentId: string;
    };
    assert.equal(created.environmentId, "env-join-test");
    assert.match(created.request.verificationCode, /^\d{3}-\d{3}$/);
    assert.ok(broadcasts.some((b) => b.type === "device.join.updated"));

    // 2. Trusted device lists devices + pending requests
    const listRes = await app.request("/api/devices", {
      headers: { Authorization: `Bearer ${adminToken}` },
    });
    assert.equal(listRes.status, 200);
    const listBody = (await listRes.json()) as {
      currentDeviceId: string;
      devices: Array<{ id: string; label: string }>;
      pendingRequests: Array<{ id: string }>;
    };
    assert.equal(listBody.currentDeviceId, "dev-admin");
    assert.equal(listBody.devices.length, 1);
    assert.equal(listBody.pendingRequests.length, 1);

    // 3. Trusted device approves join request
    const approveRes = await app.request(`/api/devices/join-requests/${created.request.id}/approve`, {
      method: "POST",
      headers: {
        Authorization: `Bearer ${adminToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({}),
    });
    assert.equal(approveRes.status, 200);

    // 4. New device polls and receives accessToken
    const pollRes = await app.request(`/api/pair/request/${created.request.id}/poll`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ pollSecret: created.pollSecret }),
    });
    assert.equal(pollRes.status, 200);
    const polled = (await pollRes.json()) as {
      status: string;
      deviceId: string;
      accessToken: string;
    };
    assert.equal(polled.status, "approved");
    assert.ok(polled.accessToken.startsWith("kc_"));

    // 5. Newly approved device can authenticate to /api/devices
    const authedRes = await app.request("/api/devices", {
      headers: { Authorization: `Bearer ${polled.accessToken}` },
    });
    assert.equal(authedRes.status, 200);

    // 6. Admin revokes the newly added device -> token immediately rejected
    const delRes = await app.request(`/api/devices/${polled.deviceId}`, {
      method: "DELETE",
      headers: { Authorization: `Bearer ${adminToken}` },
    });
    assert.equal(delRes.status, 200);

    const afterRevoke = await app.request("/api/devices", {
      headers: { Authorization: `Bearer ${polled.accessToken}` },
    });
    assert.equal(afterRevoke.status, 401);
  } finally {
    cleanup();
  }
});
