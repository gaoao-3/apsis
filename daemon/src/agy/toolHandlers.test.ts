import assert from "node:assert/strict";
import test from "node:test";

import { KeyCodeDatabase } from "../db.ts";
import { buildAgyToolHandlers } from "./toolHandlers.ts";

function makeDeps(): {
  readonly db: KeyCodeDatabase;
  readonly handlers: ReturnType<typeof buildAgyToolHandlers>;
  readonly cleanup: () => void;
} {
  const db = new KeyCodeDatabase(":memory:");
  const handlers = buildAgyToolHandlers({
    db,
    environmentId: "env-test",
    hostname: () => "hina-SER",
    listAccounts: () => [
      { id: "acc-a", email: "a@example.com" },
      { id: "acc-b", email: "b@example.com" },
    ],
    listDisabledAccounts: () => [{ id: "acc-c", email: "c@example.com" }],
    defaultAccountId: () => "acc-b",
    cachedQuotas: () => [
      {
        accountId: "acc-a",
        checkedAt: "2026-12-12T05:00:00.000Z",
        error: null,
        groups: [{ displayName: "Gemini Models", buckets: [] }],
      },
    ],
  });
  // 内存库随进程结束回收；KeyCodeDatabase 没有 close()
  return { db, handlers, cleanup: () => {} };
}

test("keycode_thread_info 读真实线程行，缺失时返回 found:false", async () => {
  const { db, handlers, cleanup } = makeDeps();
  try {
    db.createThread({
      id: "thread-1",
      projectId: null,
      title: "对比页",
      cwd: "/work/repo",
      worktreePath: null,
      branch: "main",
      provider: "agy",
      modelId: "gemini-3.8-flash",
      thinkingLevel: "high",
      engine: "agy",
      agyAccount: "acc-a",
      agyMode: "plan",
      agyPermission: "ask",
    });
    const info = (await handlers.threadInfo("thread-1")) as Record<string, unknown>;
    assert.equal(info.threadId, "thread-1");
    assert.equal(info.title, "对比页");
    assert.equal(info.engine, "agy");
    assert.equal(info.modelId, "gemini-3.8-flash");
    assert.equal(info.thinkingLevel, "high");
    assert.equal(info.mode, "plan");
    assert.equal(info.permission, "ask");
    assert.equal(info.cwd, "/work/repo");
    assert.equal(info.branch, "main");

    assert.deepEqual(await handlers.threadInfo("nope"), { threadId: "nope", found: false });
  } finally {
    cleanup();
  }
});

test("keycode_host_info 汇总账号、默认账号与已缓存额度", async () => {
  const { handlers, cleanup } = makeDeps();
  try {
    const info = (await handlers.hostInfo()) as {
      hostname: string;
      environmentId: string;
      accounts: Array<{ id: string; email: string; isDefault: boolean }>;
      disabledAccounts: Array<{ id: string; email: string }>;
      quotas: Array<{ accountId: string; groups: unknown }>;
    };
    assert.equal(info.hostname, "hina-SER");
    assert.equal(info.environmentId, "env-test");
    assert.deepEqual(info.accounts, [
      { id: "acc-a", email: "a@example.com", isDefault: false },
      { id: "acc-b", email: "b@example.com", isDefault: true },
    ]);
    assert.deepEqual(info.disabledAccounts, [{ id: "acc-c", email: "c@example.com" }]);
    assert.equal(info.quotas.length, 1);
    assert.equal(info.quotas[0]!.accountId, "acc-a");
  } finally {
    cleanup();
  }
});

test("keycode_create_artifact 落到 artifacts 表并返回 apsis:// 深链，list_artifacts 能读回", async () => {
  const { db, handlers, cleanup } = makeDeps();
  try {
    db.createThread({
      id: "thread-1",
      projectId: null,
      title: "对比页",
      cwd: "/work/repo",
      engine: "agy",
    });
    const created = (await handlers.createArtifact("thread-1", {
      title: "  ",
      html: "<html><body>hello</body></html>",
      note: "v1",
    })) as { id: string; title: string; link: string; version: number; sizeBytes: number };
    assert.match(created.id, /^art_[0-9a-f]{16}$/);
    assert.equal(created.title, "交互页面产物"); // 空标题回落默认值
    assert.equal(created.link, `apsis://artifact/${created.id}`);
    assert.equal(created.version, 1);
    assert.equal(created.sizeBytes, Buffer.byteLength("<html><body>hello</body></html>"));

    // 真的写进了库，并挂在当前线程上
    const listed = (await handlers.listArtifacts("thread-1")) as Array<{ id: string; title: string; kind: string }>;
    assert.deepEqual(
      listed.map((item) => item.id),
      [created.id],
    );
    assert.equal(listed[0]!.kind, "html");
    assert.equal(db.listArtifacts({ threadId: "thread-1" }).length, 1);

    // 空 HTML 直接报错，避免写入空产物
    await assert.rejects(
      () => handlers.createArtifact("thread-1", { title: "空", html: "   " }),
      /html 不能为空/,
    );

    // 超大 HTML 被挡在上限外
    await assert.rejects(
      () => handlers.createArtifact("thread-1", { title: "大", html: "<p>" + "x".repeat(4 * 1024 * 1024) + "</p>" }),
      /页面产物过大/,
    );
  } finally {
    cleanup();
  }
});

test("keycode_send_to_user 写进会话并推送通知，空文本与超长被拒", async () => {
  const db = new KeyCodeDatabase(":memory:");
  const appended: string[] = [];
  const pushed: Array<{ title: string; body: string }> = [];
  const handlers = buildAgyToolHandlers({
    db,
    environmentId: "env-test",
    hostname: () => "hina-SER",
    listAccounts: () => [],
    listDisabledAccounts: () => [],
    defaultAccountId: () => null,
    cachedQuotas: () => [],
    appendUserFacingMessage: (threadId, text) => {
      appended.push(`${threadId}:${text}`);
      return { id: "msg-1" };
    },
    pushNotification: async (_threadId, title, body) => {
      pushed.push({ title, body });
    },
  });
  db.createThread({
    id: "thread-1",
    projectId: null,
    title: "长任务",
    cwd: "/tmp",
    engine: "agy",
  });

  const res = (await handlers.sendToUser("thread-1", { text: "  进度 50%  ", title: null })) as {
    delivered: boolean;
    messageId: string | null;
  };
  assert.equal(res.delivered, true);
  assert.equal(res.messageId, "msg-1");
  assert.deepEqual(appended, ["thread-1:进度 50%"]);
  // 默认标题用会话标题
  assert.deepEqual(pushed, [{ title: "KeyCode · 长任务", body: "进度 50%" }]);

  // 自定义标题优先
  await handlers.sendToUser("thread-1", { text: "完成了", title: "构建结果" });
  assert.equal(pushed[1]!.title, "构建结果");

  await assert.rejects(() => handlers.sendToUser("thread-1", { text: "   " }), /text 不能为空/);
  await assert.rejects(
    () => handlers.sendToUser("thread-1", { text: "x".repeat(2001) }),
    /text 过长/,
  );
});

test("keycode_update_artifact 递增版本、拒绝跨会话与版本冲突", async () => {
  const { db, handlers, cleanup } = makeDeps();
  try {
    for (const id of ["thread-1", "thread-2"]) {
      db.createThread({ id, projectId: null, title: id, cwd: "/tmp", engine: "agy" });
    }
    const created = (await handlers.createArtifact("thread-1", {
      title: "报告",
      html: "<p>v1</p>",
    })) as { id: string; link: string };

    const updated = (await handlers.updateArtifact("thread-1", {
      id: created.id,
      html: "<p>v2</p>",
      note: "补充结论",
      baseVersion: 1,
    })) as { id: string; version: number; link: string };
    assert.equal(updated.id, created.id);
    assert.equal(updated.version, 2);
    assert.equal(updated.link, `apsis://artifact/${created.id}`);

    // 版本冲突：基于旧版本提交要报 CONFLICT
    await assert.rejects(
      () => handlers.updateArtifact("thread-1", { id: created.id, html: "<p>v3</p>", baseVersion: 1 }),
      /CONFLICT/,
    );
    // 跨会话不允许改
    await assert.rejects(
      () => handlers.updateArtifact("thread-2", { id: created.id, html: "<p>x</p>" }),
      /只能修改当前会话/,
    );
    // 非法 id / 不存在的产物
    await assert.rejects(() => handlers.updateArtifact("thread-1", { id: "nope" }), /art_ 开头/);
    await assert.rejects(
      () => handlers.updateArtifact("thread-1", { id: "art_00000000" }),
      /产物不存在/,
    );

    // 只改标题时版本不变
    const renamed = (await handlers.updateArtifact("thread-1", {
      id: created.id,
      title: "新报告",
    })) as { title: string; version: number };
    assert.equal(renamed.title, "新报告");
    assert.equal(renamed.version, 2);
  } finally {
    cleanup();
  }
});
