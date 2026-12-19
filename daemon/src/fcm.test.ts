import assert from "node:assert/strict";
import crypto from "node:crypto";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import { KeyCodeDatabase } from "./db.ts";
import {
  buildGoogleOAuthJwt,
  FcmPushService,
  parseFcmServiceAccount,
  type FcmHttpRequester,
} from "./fcm.ts";

function makeTestServiceAccountJson(): { json: string; publicKeyPem: string } {
  const { privateKey, publicKey } = crypto.generateKeyPairSync("rsa", {
    modulusLength: 2048,
    privateKeyEncoding: { type: "pkcs8", format: "pem" },
    publicKeyEncoding: { type: "spki", format: "pem" },
  });
  const json = JSON.stringify({
    type: "service_account",
    project_id: "apsis-demo-123",
    client_email: "fcm@apsis-demo-123.iam.gserviceaccount.com",
    private_key: privateKey,
    token_uri: "https://oauth2.googleapis.com/token",
  });
  return { json, publicKeyPem: publicKey };
}

test("parseFcmServiceAccount 与 buildGoogleOAuthJwt 正确校验并生成可验证的 RS256 JWT", () => {
  const { json, publicKeyPem } = makeTestServiceAccountJson();
  const sa = parseFcmServiceAccount(json);
  assert.equal(sa.project_id, "apsis-demo-123");
  assert.equal(sa.client_email, "fcm@apsis-demo-123.iam.gserviceaccount.com");

  const jwt = buildGoogleOAuthJwt(sa, 1_700_000_000);
  const parts = jwt.split(".");
  assert.equal(parts.length, 3);
  const verifier = crypto.createVerify("RSA-SHA256");
  verifier.update(`${parts[0]}.${parts[1]}`);
  verifier.end();
  const sig = Buffer.from(parts[2]!.replace(/-/g, "+").replace(/_/g, "/"), "base64");
  assert.equal(verifier.verify(publicKeyPem, sig), true);

  assert.throws(() => parseFcmServiceAccount("{}"), /project_id/);
  assert.throws(() => parseFcmServiceAccount("not-json"), /JSON/);
});

test("FcmPushService 走 HTTP v1 推送、复用 OAuth 令牌并自动清理失效设备令牌", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-fcm-test-"));
  const db = new KeyCodeDatabase(path.join(dir, "db.sqlite"));
  try {
    db.registerDevice("dev-ok", "Pixel 9 Pro", "hash-ok");
    db.registerDevice("dev-dead", "Old Phone", "hash-dead");
    db.updateDevicePushToken("dev-ok", "fcm-token-good");
    db.updateDevicePushToken("dev-dead", "fcm-token-stale");

    let oauthCalls = 0;
    const fcmBodies: Array<Record<string, unknown>> = [];
    const requester: FcmHttpRequester = async (req) => {
      if (req.url.includes("oauth2.googleapis.com")) {
        oauthCalls += 1;
        return {
          status: 200,
          body: JSON.stringify({ access_token: "ya29.mock-token", expires_in: 3600 }),
        };
      }
      const parsed = JSON.parse(req.body) as { message: { token: string } };
      fcmBodies.push(parsed);
      if (parsed.message.token === "fcm-token-stale") {
        return {
          status: 404,
          body: JSON.stringify({ error: { status: "NOT_FOUND", message: "UNREGISTERED" } }),
        };
      }
      return { status: 200, body: JSON.stringify({ name: "projects/apsis-demo-123/messages/1" }) };
    };

    const service = new FcmPushService({ db, dataDir: dir, requester });
    assert.equal(service.getStatus().configured, false);

    const { json } = makeTestServiceAccountJson();
    const saved = service.saveServiceAccountJson(json);
    assert.equal(saved.configured, true);
    assert.equal(saved.projectId, "apsis-demo-123");
    assert.equal(saved.registeredDevices, 2);

    const res1 = await service.sendToDevices({
      threadId: "thr-1",
      kind: "completed",
      title: "构建完成",
      body: "Release APK 已生成",
    });
    assert.equal(res1.ok, true);
    assert.equal(res1.attempted, 2);
    assert.equal(res1.delivered, 1);
    assert.equal(res1.pruned, 1);
    assert.equal(oauthCalls, 1);
    // 失效设备令牌应已被自动清理
    assert.equal(db.hasDevicePushToken("dev-dead"), false);
    assert.equal(db.hasDevicePushToken("dev-ok"), true);

    // 第二次发送应复用缓存的 OAuth access_token，并透传 requestId/requestMethod 与 collapse_key
    const res2 = await service.sendToDevices({
      threadId: "thr-2",
      kind: "needs-input",
      title: "需要确认",
      body: "是否执行删除？",
      requestId: "req-99",
      requestMethod: "confirm",
    });
    assert.equal(res2.ok, true);
    assert.equal(res2.attempted, 1);
    assert.equal(oauthCalls, 1);
    assert.equal(fcmBodies.length, 3);
    const lastPayload = fcmBodies[2] as { message: { android: { collapse_key: string }; data: Record<string, string> } };
    assert.equal(lastPayload.message.android.collapse_key, "apsis_needs-input_thr-2");
    assert.equal(lastPayload.message.data.requestId, "req-99");
    assert.equal(lastPayload.message.data.requestMethod, "confirm");

    // 当目标设备已通过 WebSocket 在线时，excludeDeviceIds 应跳过 FCM 且视为成功
    const resSkipped = await service.sendToDevices(
      {
        threadId: "thr-3",
        kind: "completed",
        title: "在线会话",
        body: "已直推 WebSocket",
      },
      { excludeDeviceIds: new Set(["dev-ok"]) },
    );
    assert.equal(resSkipped.ok, true);
    assert.equal(resSkipped.attempted, 0);
    assert.equal(fcmBodies.length, 3);

    const removed = service.removeServiceAccount();
    assert.equal(removed.configured, false);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
