import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { gzipSync } from "node:zlib";
import {
  HubConnectClient,
  HubRpcError,
  parseConnectFrames,
} from "./HubConnectClient.ts";

function makeEnvelope(flags: number, obj: unknown): Buffer {
  const inner =
    typeof obj === "string"
      ? Buffer.from(obj, "utf8")
      : obj === undefined
        ? Buffer.alloc(0)
        : Buffer.from(JSON.stringify(obj), "utf8");
  const out = Buffer.alloc(5 + inner.length);
  out[0] = flags;
  out.writeUInt32BE(inner.length, 1);
  inner.copy(out, 5);
  return out;
}

test("parseConnectFrames reassembles envelopes split at every byte offset", () => {
  const full = Buffer.concat([
    makeEnvelope(0, { a: 1, text: "你好" }),
    makeEnvelope(0, { b: [1, 2, 3] }),
    makeEnvelope(0x02, {}),
  ]);
  for (let split = 1; split < full.length; split++) {
    const first = full.subarray(0, split);
    const second = full.subarray(split);
    const frames: number[] = [];
    const rest = parseConnectFrames(first, (f) => frames.push(f.flags));
    const finalRest = parseConnectFrames(
      Buffer.concat([rest, second]),
      (f) => frames.push(f.flags),
    );
    assert.equal(finalRest.length, 0, `trailing bytes at split ${split}`);
    assert.deepEqual(frames, [0, 0, 2], `split at byte ${split}`);
  }
});

test("parseConnectFrames handles multiple frames in one buffer", () => {
  const full = Buffer.concat([
    makeEnvelope(0, { n: 1 }),
    makeEnvelope(0, { n: 2 }),
    makeEnvelope(0, { n: 3 }),
  ]);
  const values: unknown[] = [];
  const rest = parseConnectFrames(full, (f) =>
    values.push(JSON.parse(f.payload.toString("utf8"))),
  );
  assert.equal(rest.length, 0);
  assert.deepEqual(values, [{ n: 1 }, { n: 2 }, { n: 3 }]);
});

test("HubConnectClient.unary refreshes CSRF token on 401 and maps RPC errors", async (t) => {
  let token = "token-v1";
  let staleTokenRejected = false;

  const server = http.createServer((req, res) => {
    const chunks: Buffer[] = [];
    req.on("data", (c: Buffer) => chunks.push(c));
    req.on("end", () => {
      const gotToken = req.headers["x-antigravity-csrf-token"];
      if (req.url?.endsWith("/healthz")) {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ status: "ok" }));
        return;
      }
      if (gotToken !== token) {
        staleTokenRejected = true;
        res.writeHead(401, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ code: "unauthenticated", message: "bad csrf" }));
        return;
      }
      if (req.url?.includes("BadRequest")) {
        res.writeHead(400, { "Content-Type": "application/json" });
        res.end(
          JSON.stringify({
            code: "invalid_argument",
            message: "plan model not specified",
          }),
        );
        return;
      }
      const body = chunks.length > 0 ? Buffer.concat(chunks).toString("utf8") : "{}";
      res.writeHead(200, { "Content-Type": "application/json" });
      res.end(JSON.stringify({ echo: JSON.parse(body), sawToken: gotToken }));
    });
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());

  const addr = server.address();
  assert.ok(addr && typeof addr === "object");
  const port = addr.port;

  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "agy-hub-client-test-"));
  t.after(() => fs.rmSync(tmpDir, { recursive: true, force: true }));
  const descPath = path.join(tmpDir, "hub_4400.json");
  fs.writeFileSync(
    descPath,
    JSON.stringify({ httpPort: port, csrfToken: "token-v1", pid: process.pid }),
  );

  const client = new HubConnectClient({
    hubDescriptorPath: descPath,
    autoStart: false,
  });

  assert.equal(await client.checkHealth(), true);

  // Rotate token out-of-band so client's cached token becomes stale.
  token = "token-v2";
  fs.writeFileSync(
    descPath,
    JSON.stringify({ httpPort: port, csrfToken: "token-v2", pid: process.pid }),
  );

  const out = await client.unary<{ echo: { hello: string }; sawToken: string }>(
    "GetTest",
    { hello: "world" },
  );
  assert.equal(staleTokenRejected, true);
  assert.equal(out.sawToken, "token-v2");
  assert.deepEqual(out.echo, { hello: "world" });

  await assert.rejects(
    client.unary("BadRequest", {}),
    (err: unknown) => {
      assert.ok(err instanceof HubRpcError);
      assert.equal(err.code, "invalid_argument");
      assert.equal(err.httpStatus, 400);
      assert.match(err.message, /plan model not specified/);
      return true;
    },
  );
});

test("HubConnectClient.stream decodes byte-split, gzip and end-stream frames", async (t) => {
  const server = http.createServer((req, res) => {
    req.on("data", () => undefined);
    req.on("end", () => {
      if (req.url?.endsWith("/healthz")) {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ status: "ok" }));
        return;
      }
      if (req.headers["content-type"] !== "application/connect+json") {
        res.writeHead(415);
        res.end();
        return;
      }
      res.writeHead(200, { "Content-Type": "application/connect+json" });
      const gz = gzipSync(JSON.stringify({ text: "compressed-你好" }));
      const rawGzFrame = Buffer.alloc(5 + gz.length);
      rawGzFrame[0] = 0x01;
      rawGzFrame.writeUInt32BE(gz.length, 1);
      gz.copy(rawGzFrame, 5);

      const full = Buffer.concat([
        makeEnvelope(0, { seq: 1 }),
        rawGzFrame,
        makeEnvelope(0x02, {}),
      ]);
      let offset = 0;
      const sizes = [1, 2, 4, 3, 1, 7, 2, 19];
      let idx = 0;
      const timer = setInterval(() => {
        if (offset >= full.length) {
          clearInterval(timer);
          res.end();
          return;
        }
        const size = sizes[idx % sizes.length] ?? 1;
        idx++;
        res.write(full.subarray(offset, Math.min(full.length, offset + size)));
        offset += size;
      }, 5);
      res.on("close", () => clearInterval(timer));
    });
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");

  const client = new HubConnectClient({
    baseUrl: `http://127.0.0.1:${addr.port}`,
    csrfToken: "test",
    autoStart: false,
  });

  const got: unknown[] = [];
  for await (const item of client.stream("TestStream", { x: 1 })) {
    got.push(item);
  }
  assert.deepEqual(got, [{ seq: 1 }, { text: "compressed-你好" }]);
});

test("HubConnectClient.stream throws HubRpcError on Connect end-stream error", async (t) => {
  const server = http.createServer((req, res) => {
    req.on("data", () => undefined);
    req.on("end", () => {
      if (req.url?.endsWith("/healthz")) {
        res.writeHead(200, { "Content-Type": "application/json" });
        res.end(JSON.stringify({ status: "ok" }));
        return;
      }
      res.writeHead(200, { "Content-Type": "application/connect+json" });
      res.write(makeEnvelope(0, { ok: true }));
      res.end(
        makeEnvelope(0x02, {
          error: { code: "not_found", message: "trajectory not found: abc" },
        }),
      );
    });
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  t.after(() => server.close());
  const addr = server.address();
  assert.ok(addr && typeof addr === "object");

  const client = new HubConnectClient({
    baseUrl: `http://127.0.0.1:${addr.port}`,
    csrfToken: "test",
    autoStart: false,
  });

  const got: unknown[] = [];
  await assert.rejects(
    async () => {
      for await (const item of client.stream("TestStream", {})) {
        got.push(item);
      }
    },
    (err: unknown) => {
      assert.ok(err instanceof HubRpcError);
      assert.equal(err.code, "not_found");
      assert.match(err.message, /trajectory not found: abc/);
      return true;
    },
  );
  assert.deepEqual(got, [{ ok: true }]);
});
