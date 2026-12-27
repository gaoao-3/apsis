import assert from "node:assert/strict";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import test from "node:test";

import {
  buildApsisHubContextBlock,
  buildArtifactProcessEnv,
  ensureArtifactCliDir,
  extractBrainArtifactsFromMessage,
  extractInlineArtifactsFromMessage,
  hasApsisContextBlock,
  stripApsisContextBlock,
} from "./artifacts.ts";
import { KeyCodeDatabase } from "./db.ts";

function createTempDb(): { db: KeyCodeDatabase; dir: string } {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-artifacts-test-"));
  const db = new KeyCodeDatabase(path.join(dir, "test.sqlite"));
  return { db, dir };
}

test("KeyCodeDatabase 页面产物支持创建、多版本更新、乐观锁冲突检测、恢复与软删除", () => {
  const { db, dir } = createTempDb();
  try {
    const v1 = db.createArtifact({
      title: "登录页设计稿",
      kind: "html",
      content: "<!DOCTYPE html><html><body><h1>v1</h1></body></html>",
      note: "初版原型",
      workspaceCwd: "/tmp/demo-repo",
    });
    assert.ok(v1.id.startsWith("art_"));
    assert.equal(v1.currentVersion, 1);
    assert.equal(v1.version, 1);
    assert.equal(v1.versions.length, 1);
    assert.equal(v1.latestNote, "初版原型");

    const v2 = db.updateArtifact(v1.id, {
      content: "<!DOCTYPE html><html><body><h1>v2</h1></body></html>",
      note: "加入暗黑模式",
      baseVersion: 1,
    });
    assert.equal(v2.currentVersion, 2);
    assert.equal(v2.versions.length, 2);
    assert.equal(v2.content.includes("<h1>v2</h1>"), true);

    // 乐观锁：使用过期的 baseVersion=1 应拒绝
    assert.throws(
      () => db.updateArtifact(v1.id, { content: "<p>stale</p>", baseVersion: 1 }),
      /CONFLICT:/,
    );

    // 读取历史版本 v1
    const oldV1 = db.getArtifact(v1.id, 1);
    assert.equal(oldV1?.version, 1);
    assert.equal(oldV1?.content.includes("<h1>v1</h1>"), true);

    // 恢复 v1 会创建 v3
    const v3 = db.restoreArtifactVersion(v1.id, 1);
    assert.equal(v3?.currentVersion, 3);
    assert.equal(v3?.content.includes("<h1>v1</h1>"), true);
    assert.equal(v3?.latestNote, "恢复自 v1");

    // 列表查询与过滤
    const listed = db.listArtifacts({ workspaceCwd: "/tmp/demo-repo", query: "登录" });
    assert.equal(listed.length, 1);
    assert.equal(listed[0]?.id, v1.id);

    // 软删除后不可再查到
    assert.equal(db.deleteArtifact(v1.id), true);
    assert.equal(db.getArtifact(v1.id), null);
    assert.equal(db.listArtifacts({ workspaceCwd: "/tmp/demo-repo" }).length, 0);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("extractInlineArtifactsFromMessage 自动落库 ```apsis-artifact 围栏并替换为紧凑卡片标记", () => {
  const { db, dir } = createTempDb();
  try {
    const reply = [
      "我为你生成了一份交互式原型：",
      "",
      '```apsis-artifact title="消息主链路看板" kind="html" note="初版看板"',
      "<!DOCTYPE html><html><head><title>Ignored</title></head><body><h1>Dashboard</h1></body></html>",
      "```",
      "",
      "点击上方卡片即可全屏查看。",
    ].join("\n");

    const res = extractInlineArtifactsFromMessage({
      text: reply,
      db,
      threadId: "thr_1",
      workspaceCwd: "/tmp/persona",
    });

    assert.equal(res.artifacts.length, 1);
    const saved = res.artifacts[0]!;
    assert.equal(saved.title, "消息主链路看板");
    assert.equal(saved.kind, "html");
    assert.equal(saved.currentVersion, 1);
    assert.ok(res.text.includes(`<!--apsis-artifact: ${saved.id}-->`));
    assert.ok(!res.text.includes("<h1>Dashboard</h1>"));

    // 第二轮带 id="art_xxx" 更新为 v2
    const replyV2 = [
      `\`\`\`apsis-artifact id="${saved.id}" note="优化深色配色"`,
      "<!DOCTYPE html><html><body><h1>Dashboard v2</h1></body></html>",
      "```",
    ].join("\n");
    const resV2 = extractInlineArtifactsFromMessage({
      text: replyV2,
      db,
      threadId: "thr_1",
      workspaceCwd: "/tmp/persona",
    });
    assert.equal(resV2.artifacts[0]?.currentVersion, 2);
    assert.equal(db.getArtifact(saved.id)?.currentVersion, 2);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("ensureArtifactCliDir 与 buildArtifactProcessEnv 正确生成可执行 CLI 并注入受限环境变量", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "apsis-cli-test-"));
  try {
    const binDir = ensureArtifactCliDir(dir);
    const cliPath = path.join(binDir, "apsis-artifact");
    assert.ok(fs.existsSync(cliPath));
    if (process.platform === "win32") {
      const cmdPath = path.join(binDir, "apsis-artifact.cmd");
      assert.ok(fs.existsSync(cmdPath), "Windows 下应生成 apsis-artifact.cmd");
      const cmdContent = fs.readFileSync(cmdPath, "utf8");
      assert.ok(cmdContent.includes("%~dp0apsis-artifact"));
    } else {
      const stat = fs.statSync(cliPath);
      assert.ok((stat.mode & 0o111) !== 0, "apsis-artifact 应具备可执行权限");
    }

    const env = buildArtifactProcessEnv(
      {
        dataDir: dir,
        dbPath: path.join(dir, "db.sqlite"),
        sessionsDir: dir,
        worktreesDir: dir,
        uploadsDir: dir,
        host: "127.0.0.1",
        port: 3888,
        piBin: "pi",
        agyBin: "agy",
        agyAccountsDir: dir,
        agyDisabledAccountsDir: dir,
        agyDefaultAccount: "",
        agyAutoApprove: false,
        turnStallMs: 120_000,
        artifactToken: "arttok_test",
        artifactBinDir: binDir,
      },
      "thr_abc",
      "/tmp/proj",
      { PATH: "/usr/bin" },
    );
    assert.equal(env.APSIS_DAEMON_URL, "http://127.0.0.1:3888");
    assert.equal(env.APSIS_ARTIFACT_TOKEN, "arttok_test");
    assert.equal(env.APSIS_THREAD_ID, "thr_abc");
    assert.equal(env.APSIS_WORKSPACE_CWD, "/tmp/proj");
    assert.ok(env.PATH?.startsWith(`${binDir}${path.delimiter}`));
  } finally {
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("extractInlineArtifactsFromMessage 传入 existingText 时复用已落库标记且不重复创建产物", () => {
  const { db, dir } = createTempDb();
  try {
    const cliArt = db.createArtifact({
      title: "CLI 创建的产物",
      kind: "html",
      content: "<h1>CLI</h1>",
      threadId: "thr_hub",
      workspaceCwd: "/tmp/hub",
    });

    const rawFirst = [
      `CLI 产物：<!--apsis-artifact: ${cliArt.id}-->`,
      '```apsis-artifact title="围栏产物 1" kind="html"',
      "<h1>Fence 1</h1>",
      "```",
    ].join("\n");

    const first = extractInlineArtifactsFromMessage({
      text: rawFirst,
      db,
      threadId: "thr_hub",
      workspaceCwd: "/tmp/hub",
    });
    assert.equal(first.artifacts.length, 1);
    const fence1Id = first.artifacts[0]!.id;
    assert.equal(db.listArtifacts({ threadId: "thr_hub" }).length, 2);

    // 同一消息重投影（如重启后 initialLoad）：应复用 fence1Id，不新建重复产物
    const replay = extractInlineArtifactsFromMessage({
      text: rawFirst,
      existingText: first.text,
      db,
      threadId: "thr_hub",
      workspaceCwd: "/tmp/hub",
    });
    assert.equal(replay.artifacts.length, 0);
    assert.equal(replay.text, first.text);
    assert.equal(db.listArtifacts({ threadId: "thr_hub" }).length, 2);

    // 同一消息后续新增第二个围栏：复用第一个，只新建第二个
    const rawWithSecond = [
      rawFirst,
      '```apsis-artifact title="围栏产物 2" kind="svg"',
      "<svg></svg>",
      "```",
    ].join("\n");
    const second = extractInlineArtifactsFromMessage({
      text: rawWithSecond,
      existingText: first.text,
      db,
      threadId: "thr_hub",
      workspaceCwd: "/tmp/hub",
    });
    assert.equal(second.artifacts.length, 1);
    assert.ok(second.text.includes(`<!--apsis-artifact: ${cliArt.id}-->`));
    assert.ok(second.text.includes(`<!--apsis-artifact: ${fence1Id}-->`));
    assert.ok(second.text.includes(`<!--apsis-artifact: ${second.artifacts[0]!.id}-->`));
    assert.equal(db.listArtifacts({ threadId: "thr_hub" }).length, 3);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});

test("buildApsisHubContextBlock 与 stripApsisContextBlock 往返保留纯用户正文", () => {
  const block = buildApsisHubContextBlock("thr_123", "/tmp/demo");
  assert.equal(hasApsisContextBlock(block), true);
  assert.ok(block.includes('--thread "thr_123" --cwd "/tmp/demo"'));
  assert.ok(block.includes("apsis-artifact"));

  const combined = `${block}\n\n帮我做一个交互式看板`;
  assert.equal(hasApsisContextBlock(combined), true);
  assert.equal(stripApsisContextBlock(combined), "帮我做一个交互式看板");
  assert.equal(stripApsisContextBlock("普通消息不变"), "普通消息不变");
});

test("extractBrainArtifactsFromMessage 自动将 write_file 脑目录产物入库、内联本地图片并支持重放去重与升版", () => {
  const { db, dir } = createTempDb();
  try {
    const convId = "conv-1234";
    const brainDir = path.join(dir, ".gemini", "antigravity-cli", "brain", convId);
    const scratchDir = path.join(brainDir, "scratch");
    const sysDir = path.join(brainDir, ".system_generated", "logs");
    fs.mkdirSync(scratchDir, { recursive: true });
    fs.mkdirSync(sysDir, { recursive: true });

    // 1x1 PNG
    const tinyPng = Buffer.from(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
      "base64",
    );
    const imgPath = path.join(scratchDir, "cmp.png");
    fs.writeFileSync(imgPath, tinyPng);

    const previewMdPath = path.join(brainDir, "preview.md");
    fs.writeFileSync(previewMdPath, `# 对比预览\n\n![前后对比](${imgPath})\n\n完成。`, "utf8");

    const plainMdPath = path.join(brainDir, "notes.md");
    fs.writeFileSync(plainMdPath, "# 纯文本说明\n\n无图片。", "utf8");

    const sysLogPath = path.join(sysDir, "ignored.md");
    fs.writeFileSync(sysLogPath, "# Internal log", "utf8");

    const msgText = [
      `预览：[preview.md](file://${previewMdPath})`,
      `说明：[notes.md](file://${plainMdPath})`,
      `日志：[ignored.md](file://${sysLogPath})`,
    ].join("\n");

    const res1 = extractBrainArtifactsFromMessage({
      text: msgText,
      db,
      threadId: "thr_b",
      workspaceCwd: dir,
    });
    assert.equal(res1.artifacts.length, 2);
    const previewArt = res1.artifacts[0]!;
    const plainArt = res1.artifacts[1]!;
    assert.equal(previewArt.kind, "html");
    assert.equal(plainArt.kind, "markdown");
    assert.ok(db.getArtifact(previewArt.id)!.content.includes("data:image/png;base64,"));
    assert.ok(res1.text.includes(`[preview.md](apsis://artifact/${previewArt.id})`));
    assert.ok(res1.text.includes(`[notes.md](apsis://artifact/${plainArt.id})`));
    assert.ok(res1.text.includes(`[ignored.md](file://${sysLogPath})`), ".system_generated must remain ignored");

    // 重放不重复创建
    const resReplay = extractBrainArtifactsFromMessage({
      text: msgText,
      db,
      threadId: "thr_b",
      workspaceCwd: dir,
    });
    assert.equal(resReplay.artifacts.length, 0);
    assert.equal(db.listArtifacts({ threadId: "thr_b" }).length, 2);
    assert.equal(resReplay.text, res1.text);

    // 内容更新自动升版 v2
    fs.writeFileSync(plainMdPath, "# 纯文本说明\n\n已更新内容。", "utf8");
    const resUpdate = extractBrainArtifactsFromMessage({
      text: msgText,
      db,
      threadId: "thr_b",
      workspaceCwd: dir,
    });
    assert.equal(resUpdate.artifacts.length, 1);
    assert.equal(resUpdate.artifacts[0]!.id, plainArt.id);
    assert.equal(resUpdate.artifacts[0]!.currentVersion, 2);

    // 独立脑目录 PNG/WebP 截图链接自动入库为可缩放 HTML 图片预览卡片（并过滤 .system_generated）
    const sysPngPath = path.join(sysDir, "internal.png");
    fs.writeFileSync(sysPngPath, tinyPng);
    const imgMsg = `实机截图：[cmp.png](file://${imgPath}) 与忽略：[internal.png](file://${sysPngPath})`;
    const resImg = extractBrainArtifactsFromMessage({
      text: imgMsg,
      db,
      threadId: "thr_b",
      workspaceCwd: dir,
    });
    assert.equal(resImg.artifacts.length, 1);
    const imgArt = resImg.artifacts[0]!;
    assert.equal(imgArt.kind, "html");
    assert.equal(imgArt.title, "cmp.png");
    const imgDetail = db.getArtifact(imgArt.id)!;
    assert.ok(imgDetail.content.includes("data:image/png;base64,"));
    assert.ok(imgDetail.content.includes("toggleZoom"));
    assert.ok(resImg.text.includes(`[cmp.png](apsis://artifact/${imgArt.id})`));
    assert.ok(resImg.text.includes(`[internal.png](file://${sysPngPath})`));

    // 重放不重复创建
    const resImgReplay = extractBrainArtifactsFromMessage({
      text: imgMsg,
      db,
      threadId: "thr_b",
      workspaceCwd: dir,
    });
    assert.equal(resImgReplay.artifacts.length, 0);
    assert.equal(resImgReplay.text, resImg.text);
  } finally {
    db.sqlite.close();
    fs.rmSync(dir, { recursive: true, force: true });
  }
});
