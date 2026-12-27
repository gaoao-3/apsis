import assert from "node:assert/strict";
import test from "node:test";

import { AgyToolBridge } from "./toolBridge.ts";

function makeBridge(): {
  readonly bridge: AgyToolBridge;
  readonly calls: string[];
  readonly cleanup: () => void;
} {
  const calls: string[] = [];
  const bridge = new AgyToolBridge({
    threadInfo: async (threadId) => {
      calls.push(`thread:${threadId}`);
      return { threadId, title: "测试会话" };
    },
    hostInfo: async () => {
      calls.push("host");
      return { hostname: "hina-SER" };
    },
    createArtifact: async (threadId, input) => {
      calls.push(`artifact:${threadId}:${input.title}`);
      return { id: "art_test", link: "apsis://artifact/art_test" };
    },
    listArtifacts: async (threadId) => {
      calls.push(`list:${threadId}`);
      return [];
    },
    sendToUser: async (threadId, input) => {
      calls.push(`user:${threadId}:${input.text}`);
      return { delivered: true, messageId: "msg_test" };
    },
    updateArtifact: async (threadId, input) => {
      calls.push(`update:${threadId}:${input.id}`);
      return { id: input.id, version: 2 };
    },
  });
  return { bridge, calls, cleanup: () => bridge.stop() };
}

async function post(
  port: number,
  body: unknown,
  token?: string,
  path = "/mcp",
): Promise<{ status: number; text: string; json: unknown }> {
  const res = await fetch(`http://127.0.0.1:${port}${path}`, {
    method: "POST",
    headers: {
      "content-type": "application/json",
      ...(token ? { authorization: `Bearer ${token}` } : {}),
    },
    body: JSON.stringify(body),
  });
  const text = await res.text();
  return { status: res.status, text, json: text ? JSON.parse(text) : null };
}

function tokenOf(spec: Record<string, unknown>): string {
  const headers = spec.headers as Array<{ name: string; value: string }>;
  const match = /^Bearer (.+)$/.exec(headers[0]?.value ?? "");
  assert.ok(match, "spec 必须带 bearer token");
  return match[1]!;
}

test("工具桥：未启动时不发 spec，启动后按线程发独立 token", async () => {
  const { bridge, cleanup } = makeBridge();
  try {
    assert.equal(bridge.serverSpecFor("t1"), null);
    const port = await bridge.start();
    assert.ok(port > 0);
    // 幂等
    assert.equal(await bridge.start(), port);

    const spec = bridge.serverSpecFor("t1")!;
    assert.equal(spec.type, "http");
    assert.equal(spec.name, "apsis");
    assert.equal(spec.url, `http://127.0.0.1:${port}/mcp`);
    // 同线程复用 token
    assert.deepEqual(bridge.serverSpecFor("t1"), spec);
    assert.notEqual(tokenOf(bridge.serverSpecFor("t2")!), tokenOf(spec));
  } finally {
    cleanup();
  }
});

test("工具桥：撤销线程 token 后旧 token 立刻失效，重新分配会换新 token", async () => {
  const { bridge, cleanup } = makeBridge();
  try {
    const port = await bridge.start();
    const oldToken = tokenOf(bridge.serverSpecFor("thread-1")!);

    assert.equal(bridge.revokeThread("thread-1"), true);
    assert.equal(bridge.revokeThread("thread-1"), false);

    const rejected = await post(port, { jsonrpc: "2.0", id: 1, method: "initialize" }, oldToken);
    assert.equal(rejected.status, 401);

    const fresh = tokenOf(bridge.serverSpecFor("thread-1")!);
    assert.notEqual(fresh, oldToken);
    const accepted = await post(port, { jsonrpc: "2.0", id: 2, method: "initialize" }, fresh);
    assert.equal(accepted.status, 200);
  } finally {
    cleanup();
  }
});

test("工具桥：鉴权、initialize、tools/list 与 tools/call 全链路", async () => {
  const { bridge, calls, cleanup } = makeBridge();
  try {
    const port = await bridge.start();
    const token = tokenOf(bridge.serverSpecFor("thread-1")!);

    // 无 token / 错误 token / 错误路径
    assert.equal((await post(port, { jsonrpc: "2.0", id: 1, method: "initialize" })).status, 401);
    assert.equal((await post(port, { jsonrpc: "2.0", id: 1, method: "initialize" }, "nope")).status, 401);
    assert.equal(
      (await post(port, { jsonrpc: "2.0", id: 1, method: "initialize" }, token, "/other")).status,
      404,
    );

    const init = await post(
      port,
      {
        jsonrpc: "2.0",
        id: 1,
        method: "initialize",
        params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "agy" } },
      },
      token,
    );
    assert.equal(init.status, 200);
    const initResult = (init.json as { result: { protocolVersion: string; serverInfo: { name: string } } })
      .result;
    assert.equal(initResult.protocolVersion, "2025-06-18");
    assert.equal(initResult.serverInfo.name, "apsis");

    // 通知回 202 且无响应体
    const notified = await post(
      port,
      { jsonrpc: "2.0", method: "notifications/initialized" },
      token,
    );
    assert.equal(notified.status, 202);
    assert.equal(notified.text, "");

    const list = await post(port, { jsonrpc: "2.0", id: 2, method: "tools/list" }, token);
    const tools = (list.json as { result: { tools: Array<{ name: string }> } }).result.tools;
    assert.deepEqual(tools.map((tool) => tool.name), [
      "apsis_thread_info",
      "apsis_host_info",
      "apsis_create_artifact",
      "apsis_list_artifacts",
      "apsis_send_to_user",
      "apsis_update_artifact",
    ]);

    // 调用会把线程 ID 传进 handler（同时验证旧 keycode_* 别名兼容）
    const called = await post(
      port,
      { jsonrpc: "2.0", id: 3, method: "tools/call", params: { name: "apsis_thread_info", arguments: {} } },
      token,
    );
    const content = (called.json as { result: { content: Array<{ text: string }> } }).result.content;
    assert.equal(JSON.parse(content[0]!.text).threadId, "thread-1");
    assert.deepEqual(calls, ["thread:thread-1"]);

    const legacyCalled = await post(
      port,
      { jsonrpc: "2.0", id: 31, method: "tools/call", params: { name: "keycode_thread_info", arguments: {} } },
      token,
    );
    const legacyContent = (legacyCalled.json as { result: { content: Array<{ text: string }> } }).result.content;
    assert.equal(JSON.parse(legacyContent[0]!.text).threadId, "thread-1");

    const artifact = await post(
      port,
      {
        jsonrpc: "2.0",
        id: 4,
        method: "tools/call",
        params: {
          name: "apsis_create_artifact",
          arguments: { title: "对比页", html: "<html><body>hi</body></html>" },
        },
      },
      token,
    );
    assert.match(artifact.text, /apsis:\/\/artifact\/art_test/);
    assert.deepEqual(calls.slice(2), ["artifact:thread-1:对比页"]);

    // 未知工具是 JSON-RPC 错误，而不是崩溃
    const unknown = await post(
      port,
      { jsonrpc: "2.0", id: 5, method: "tools/call", params: { name: "nope", arguments: {} } },
      token,
    );
    assert.equal((unknown.json as { error: { code: number } }).error.code, -32602);
  } finally {
    cleanup();
  }
});

test("工具桥：handler 抛错时返回 isError 的 content，不泄漏成 500", async () => {
  const bridge = new AgyToolBridge({
    threadInfo: async () => {
      throw new Error("会话不存在");
    },
    hostInfo: async () => ({}),
    createArtifact: async () => ({}),
    listArtifacts: async () => [],
    sendToUser: async () => ({ delivered: true }),
    updateArtifact: async () => ({ version: 2 }),
  });
  try {
    const port = await bridge.start();
    const token = tokenOf(bridge.serverSpecFor("t")!);
    const res = await post(
      port,
      { jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "keycode_thread_info", arguments: {} } },
      token,
    );
    assert.equal(res.status, 200);
    const result = (res.json as { result: { isError: boolean; content: Array<{ text: string }> } }).result;
    assert.equal(result.isError, true);
    assert.match(result.content[0]!.text, /会话不存在/);
  } finally {
    bridge.stop();
  }
});
