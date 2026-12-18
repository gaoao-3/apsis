import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { DatabaseSync } from "node:sqlite";
import test from "node:test";

import {
  decodeAgyGenMetadataBlob,
  decodeAgyTrajectoryWorkspaceUris,
  normalizeAgyContextBreakdown,
  readAgySessionWorkspacePaths,
  readLatestAgyStepTelemetry,
} from "./telemetryReader.ts";

function encodeVarint(value: number | bigint): number[] {
  let v = typeof value === "bigint" ? value : BigInt(value);
  const out: number[] = [];
  while (v >= 0x80n) {
    out.push(Number((v & 0x7fn) | 0x80n));
    v >>= 7n;
  }
  out.push(Number(v));
  return out;
}

function pbVarint(fieldNum: number, value: number | bigint): Uint8Array {
  return Uint8Array.from([...encodeVarint((fieldNum << 3) | 0), ...encodeVarint(value)]);
}

function pbBytes(fieldNum: number, payload: Uint8Array): Uint8Array {
  return Uint8Array.from([
    ...encodeVarint((fieldNum << 3) | 2),
    ...encodeVarint(payload.length),
    ...payload,
  ]);
}

function pbString(fieldNum: number, text: string): Uint8Array {
  return pbBytes(fieldNum, new TextEncoder().encode(text));
}

function concatBytes(...parts: Uint8Array[]): Uint8Array {
  const total = parts.reduce((sum, p) => sum + p.length, 0);
  const out = new Uint8Array(total);
  let off = 0;
  for (const p of parts) {
    out.set(p, off);
    off += p.length;
  }
  return out;
}

function encodeContextGroup(opts: {
  name: string;
  groupType?: number;
  isFixed?: boolean;
  tokens: number;
  items?: Array<{ label: string; tokens: number }>;
}): Uint8Array {
  const parts: Uint8Array[] = [pbString(1, opts.name)];
  // proto3 默认值 0 / false 在真实 wire 上会被省略
  if (opts.groupType !== undefined && opts.groupType !== 0) {
    parts.push(pbVarint(2, opts.groupType));
  }
  if (opts.isFixed !== undefined && opts.isFixed !== false) {
    parts.push(pbVarint(3, 1));
  }
  parts.push(pbVarint(4, opts.tokens));
  for (const item of opts.items ?? []) {
    parts.push(pbBytes(5, concatBytes(pbString(1, item.label), pbVarint(3, item.tokens))));
  }
  return concatBytes(...parts);
}

test("decodeAgyTrajectoryWorkspaceUris 正确解码中文路径、空格、%25 与大写协议并去重", () => {
  const sid = "sess-zh-1";
  const encodedChineseUri = "file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/projects/keycode";
  const blob1 = concatBytes(
    pbBytes(1, pbString(1, encodedChineseUri)),
    pbString(6, sid),
    pbString(7, encodedChineseUri),
  );
  const decoded1 = decodeAgyTrajectoryWorkspaceUris(blob1);
  assert.deepEqual(decoded1, {
    sessionId: sid,
    workspacePaths: ["/home/hina/数据盘/projects/keycode"],
  });

  const mixedBlob = concatBytes(
    pbString(6, sid),
    pbString(7, "file:///tmp/my%20repo/100%25%20%E4%B8%AD%E6%96%87"),
    pbString(7, "file:///home/hina/数据盘/repo"),
    pbString(7, "FILE:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98"),
    pbString(7, "/home/hina/数据盘/repo"),
    pbString(7, "file:///tmp/100%/repo"),
  );
  const decodedMixed = decodeAgyTrajectoryWorkspaceUris(mixedBlob);
  assert.deepEqual(decodedMixed, {
    sessionId: sid,
    workspacePaths: [
      "/tmp/my repo/100% 中文",
      "/home/hina/数据盘/repo",
      "/home/hina/数据盘",
      "/tmp/100%/repo",
    ],
  });
});

test("readAgySessionWorkspacePaths 从 .db 与 .meta 返回解码后的中文路径避免 resume 误判", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-agy-zh-ws-"));
  try {
    const profileDir = path.join(dir, "profile");
    const convDir = path.join(profileDir, "antigravity-acp", "conversations");
    fs.mkdirSync(convDir, { recursive: true });

    const expectedCwd = "/home/hina/数据盘/projects/keycode";
    const encodedUri = "file:///home/hina/%E6%95%B0%E6%8D%AE%E7%9B%98/projects/keycode";

    // 1. SQLite trajectory_metadata_blob（fn=1.1 与 fn=7 均为百分号编码中文 URI）
    const sidDb = "sess-zh-db";
    const db = new DatabaseSync(path.join(convDir, `${sidDb}.db`));
    db.exec("CREATE TABLE trajectory_metadata_blob (data BLOB);");
    const blob = concatBytes(
      pbBytes(1, pbString(1, encodedUri)),
      pbString(6, sidDb),
      pbString(7, encodedUri),
    );
    db.prepare("INSERT INTO trajectory_metadata_blob (data) VALUES (?)").run(blob);
    db.close();

    const dbPaths = await readAgySessionWorkspacePaths(profileDir, sidDb);
    assert.deepEqual(dbPaths, [expectedCwd]);

    // 2. .meta 文件分别记录普通中文路径与 file:// URI
    const sidMetaPlain = "sess-zh-meta-plain";
    fs.writeFileSync(path.join(convDir, `${sidMetaPlain}.meta`), JSON.stringify({ cwd: expectedCwd }));
    assert.deepEqual(await readAgySessionWorkspacePaths(profileDir, sidMetaPlain), [expectedCwd]);

    const sidMetaUri = "sess-zh-meta-uri";
    fs.writeFileSync(path.join(convDir, `${sidMetaUri}.meta`), JSON.stringify({ cwd: encodedUri }));
    assert.deepEqual(await readAgySessionWorkspacePaths(profileDir, sidMetaUri), [expectedCwd]);
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("decodeAgyGenMetadataBlob 与 normalizeAgyContextBreakdown 精确还原 Antigravity 1.6.0 分组语义", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "kc-agy-ctx-groups-"));
  try {
    const profileDir = path.join(dir, "profile");
    const convDir = path.join(profileDir, "antigravity-acp", "conversations");
    fs.mkdirSync(convDir, { recursive: true });
    const sid = "sess-ctx-160";

    const groupsBytes = concatBytes(
      pbBytes(
        1,
        encodeContextGroup({
          name: "System Prompt",
          groupType: 1,
          isFixed: true,
          tokens: 4362,
          items: [
            { label: "identity", tokens: 99 },
            { label: "artifacts", tokens: 1177 },
            { label: "guidelines", tokens: 3086 },
          ],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Mcp Tools",
          groupType: 4,
          isFixed: true,
          tokens: 196,
          items: [{ label: "mcp_servers", tokens: 196 }],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Subagents",
          groupType: 6,
          isFixed: true,
          tokens: 606,
          items: [{ label: "subagents", tokens: 606 }],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Skills",
          groupType: 5,
          isFixed: true,
          tokens: 3541,
          items: [{ label: "skills", tokens: 3541 }],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Rules",
          groupType: 3,
          isFixed: true,
          tokens: 606,
          items: [{ label: "user_rules", tokens: 606 }],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Unspecified",
          groupType: 0, // proto3 省略 fn=2
          isFixed: true,
          tokens: 4575,
          items: [{ label: "acp_system_prompt", tokens: 4575 }],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Tools",
          groupType: 2,
          isFixed: true,
          tokens: 10255,
          items: [
            { label: "read_file", tokens: 254 },
            { label: "run_command", tokens: 10001 },
          ],
        }),
      ),
      pbBytes(
        1,
        encodeContextGroup({
          name: "Chat Messages",
          groupType: 7,
          isFixed: false, // proto3 省略 fn=3
          tokens: 69012,
          items: [
            { label: "0: USER_INPUT", tokens: 174 },
            { label: "1: SYSTEM_MESSAGE", tokens: 1700 },
            { label: "2: SYSTEM_MESSAGE", tokens: 418 },
            { label: "3: PLANNER_RESPONSE", tokens: 21456 },
            { label: "4: GENERIC", tokens: 45264 },
          ],
        }),
      ),
    );

    const contextWindowMeta = concatBytes(
      pbVarint(1, 93153),
      pbBytes(3, groupsBytes),
      pbVarint(4, 512000),
    );
    const usage = concatBytes(
      pbVarint(2, 13229),
      pbVarint(3, 5446),
      pbVarint(5, 79924), // input + cacheRead = 93153，误差 0% 不触发校准缩放
      pbVarint(9, 3061),
      pbVarint(10, 2385),
    );
    const genBlob = pbBytes(
      1,
      concatBytes(
        pbBytes(4, usage),
        pbBytes(9, pbBytes(10, contextWindowMeta)),
        pbString(19, "gemini-pro-orchestrator-neon"),
      ),
    );

    const decoded = decodeAgyGenMetadataBlob(genBlob);
    assert.ok(decoded?.contextWindow);
    const unspec = decoded.contextWindow.groups.find((g) => g.name === "Unspecified");
    const tools = decoded.contextWindow.groups.find((g) => g.name === "Tools");
    const chat = decoded.contextWindow.groups.find((g) => g.name === "Chat Messages");
    assert.equal(unspec?.groupType, undefined);
    assert.equal(unspec?.isFixed, true);
    assert.equal(unspec?.items?.[0]?.label, "acp_system_prompt");
    assert.equal(tools?.groupType, 2);
    assert.equal(tools?.isFixed, true);
    assert.equal(tools?.items?.length, 2);
    assert.equal(chat?.groupType, 7);
    assert.equal(chat?.isFixed, undefined);
    assert.equal(chat?.items?.length, 5);

    const breakdown = normalizeAgyContextBreakdown(decoded.contextWindow.groups);
    const byId = new Map(breakdown.map((b) => [b.id, b.tokens]));
    assert.equal(byId.get("system"), 4362 + 606 + 4575 + 1700 + 418); // 11661
    assert.equal(byId.get("tools_mcp"), 10255 + 196 + 3541 + 606); // 14598
    assert.equal(byId.get("conversation"), 174 + 21456); // 21630
    assert.equal(byId.get("tool_outputs"), 45264);
    assert.equal(byId.get("thinking"), undefined);

    // 通过 SQLite 端到端读取验证 readLatestAgyStepTelemetry
    const db = new DatabaseSync(path.join(convDir, `${sid}.db`));
    db.exec(`
      CREATE TABLE steps (idx INTEGER PRIMARY KEY, step_type INTEGER, metadata BLOB);
      CREATE TABLE gen_metadata (idx INTEGER PRIMARY KEY, data BLOB);
    `);
    const stepMeta = concatBytes(
      pbBytes(9, usage),
      pbBytes(20, concatBytes(pbVarint(2, 4), pbVarint(3, 0))),
    );
    db.prepare("INSERT INTO gen_metadata (idx, data) VALUES (0, ?)").run(genBlob);
    db.prepare("INSERT INTO steps (idx, step_type, metadata) VALUES (4, 15, ?)").run(stepMeta);
    db.close();

    const telemetry = await readLatestAgyStepTelemetry(dir, sid, profileDir);
    assert.ok(telemetry);
    assert.equal(telemetry.maxContextTokens, 512000);
    assert.deepEqual(
      telemetry.breakdown.map((b) => ({ id: b.id, tokens: b.tokens })),
      [
        { id: "system", tokens: 11661 },
        { id: "tools_mcp", tokens: 14598 },
        { id: "conversation", tokens: 21630 },
        { id: "tool_outputs", tokens: 45264 },
      ],
    );
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("normalizeAgyContextBreakdown 处理首轮无工具输出、无扩展字段旧分组及子项总量守恒", () => {
  // 1. 首轮无 GENERIC 工具输出时，即使有内置 Tools(10255)，也不应产生假的 tool_outputs
  const firstTurn = normalizeAgyContextBreakdown([
    { name: "System Prompt", groupType: 1, isFixed: true, tokens: 4362 },
    { name: "Tools", groupType: 2, isFixed: true, tokens: 10255 },
    { name: "Unspecified", isFixed: true, tokens: 4575, items: [{ label: "acp_system_prompt", tokens: 4575 }] },
    {
      name: "Chat Messages",
      groupType: 7,
      tokens: 1200,
      items: [
        { label: "0: USER_INPUT", tokens: 200 },
        { label: "1: SYSTEM_MESSAGE", tokens: 600 },
        { label: "2: PLANNER_RESPONSE", tokens: 400 },
      ],
    },
  ]);
  assert.equal(firstTurn.find((x) => x.id === "tool_outputs"), undefined);
  assert.equal(firstTurn.find((x) => x.id === "tools_mcp")?.tokens, 10255);
  assert.equal(firstTurn.find((x) => x.id === "system")?.tokens, 4362 + 4575 + 600);
  assert.equal(firstTurn.find((x) => x.id === "conversation")?.tokens, 600);

  // 2. 仅传 { name, tokens } 的旧调用兼容：Tools/Subagents -> tools_mcp，Unspecified -> system，tool_results -> tool_outputs
  const legacyOnly = normalizeAgyContextBreakdown([
    { name: "Tools", tokens: 10255 },
    { name: "Subagents", tokens: 606 },
    { name: "Unspecified", tokens: 4575 },
    { name: "tool_results", tokens: 8500 },
  ]);
  assert.equal(legacyOnly.find((x) => x.id === "tools_mcp")?.tokens, 10255 + 606);
  assert.equal(legacyOnly.find((x) => x.id === "system")?.tokens, 4575);
  assert.equal(legacyOnly.find((x) => x.id === "tool_outputs")?.tokens, 8500);

  // 3. 子项之和小于或大于组总计 tokens 时，总量严格守恒
  const smallerItems = normalizeAgyContextBreakdown([
    {
      name: "Chat Messages",
      groupType: 7,
      tokens: 1000,
      items: [
        { label: "0: USER_INPUT", tokens: 100 },
        { label: "1: GENERIC", tokens: 700 },
      ],
    },
  ]);
  assert.equal(
    smallerItems.reduce((sum, x) => sum + x.tokens, 0),
    1000,
  );
  assert.equal(smallerItems.find((x) => x.id === "tool_outputs")?.tokens, 700);
  assert.equal(smallerItems.find((x) => x.id === "conversation")?.tokens, 300);

  const largerItems = normalizeAgyContextBreakdown([
    {
      name: "Chat Messages",
      groupType: 7,
      tokens: 1000,
      items: [
        { label: "0: USER_INPUT", tokens: 300 },
        { label: "1: SYSTEM_MESSAGE", tokens: 300 },
        { label: "2: GENERIC", tokens: 600 },
      ],
    },
  ]);
  assert.equal(
    largerItems.reduce((sum, x) => sum + x.tokens, 0),
    1000,
  );
});
