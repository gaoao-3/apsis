import assert from "node:assert/strict";
import test from "node:test";

import { buildContextSeed } from "./engines.ts";
import {
  cleanModelDisplayLabel,
  formatChannelEndpointLabel,
  formatHandoffNoticeText,
  parseHandoffNoticeText,
  planHandoffNoticeUpdate,
} from "./handoffNotice.ts";

test("formatHandoffNoticeText 与 parseHandoffNoticeText 双向往返", () => {
  const handoff = formatHandoffNoticeText({
    kind: "context_handoff",
    fromLabel: "Antigravity Hub · Gemini Helium",
    toLabel: "Pi · Claude Sonnet 4",
    carriedHistory: true,
  });
  assert.equal(
    handoff,
    "上下文交接：Antigravity Hub · Gemini Helium → Pi · Claude Sonnet 4（已携带历史摘要）",
  );
  assert.deepEqual(parseHandoffNoticeText(handoff), {
    kind: "context_handoff",
    fromLabel: "Antigravity Hub · Gemini Helium",
    toLabel: "Pi · Claude Sonnet 4",
    carriedHistory: true,
    freshContext: false,
  });

  const model = formatHandoffNoticeText({
    kind: "model_switch",
    fromLabel: "Gemini Helium",
    toLabel: "Gemini Neon",
  });
  assert.equal(model, "已切换模型：Gemini Helium → Gemini Neon");
  assert.deepEqual(parseHandoffNoticeText(model), {
    kind: "model_switch",
    fromLabel: "Gemini Helium",
    toLabel: "Gemini Neon",
    carriedHistory: false,
    freshContext: false,
  });
});

test("planHandoffNoticeUpdate 支持空会话忽略、连续切换合并与切回原点自动消除", () => {
  // 空会话不刷屏
  assert.deepEqual(
    planHandoffNoticeUpdate({
      hasConversationMessages: false,
      lastMessage: null,
      next: { kind: "model_switch", fromLabel: "A", toLabel: "B" },
    }),
    { action: "noop" },
  );

  // 首次切换模型 -> append
  const first = planHandoffNoticeUpdate({
    hasConversationMessages: true,
    lastMessage: { id: "m1", role: "assistant", text: "好的" },
    next: { kind: "model_switch", fromLabel: "Gemini Helium", toLabel: "Gemini Carbon" },
  });
  assert.deepEqual(first, {
    action: "append",
    text: "已切换模型：Gemini Helium → Gemini Carbon",
  });

  // 发送前再次切换模型 B -> C -> 合并成 A -> C
  const second = planHandoffNoticeUpdate({
    hasConversationMessages: true,
    lastMessage: { id: "sys1", role: "system", text: "已切换模型：Gemini Helium → Gemini Carbon" },
    next: { kind: "model_switch", fromLabel: "Gemini Carbon", toLabel: "Gemini Neon" },
  });
  assert.deepEqual(second, {
    action: "update",
    messageId: "sys1",
    text: "已切换模型：Gemini Helium → Gemini Neon",
  });

  // 切回原点 C -> A -> 删除冗余灰字
  const reverted = planHandoffNoticeUpdate({
    hasConversationMessages: true,
    lastMessage: { id: "sys1", role: "system", text: "已切换模型：Gemini Helium → Gemini Neon" },
    next: { kind: "model_switch", fromLabel: "Gemini Neon", toLabel: "Gemini Helium" },
  });
  assert.deepEqual(reverted, {
    action: "delete",
    messageId: "sys1",
  });

  // 兼容旧版带思考后缀标签：Gemini Neon (High) -> Carbon -> Gemini Neon 应视为切回同一基础模型并自动消除
  const revertedLegacyEffort = planHandoffNoticeUpdate({
    hasConversationMessages: true,
    lastMessage: { id: "sys_legacy", role: "system", text: "已切换模型：Gemini Neon (High) → Gemini Carbon" },
    next: { kind: "model_switch", fromLabel: "Gemini Carbon", toLabel: "Gemini Neon" },
  });
  assert.deepEqual(revertedLegacyEffort, {
    action: "delete",
    messageId: "sys_legacy",
  });

  // 跨引擎交接后紧接着换目标模型 -> 合并到交接终点，不发两条灰字
  const handoffThenModel = planHandoffNoticeUpdate({
    hasConversationMessages: true,
    lastMessage: {
      id: "sys2",
      role: "system",
      text: "上下文交接：Pi · GPT-5 → Antigravity Hub · Gemini Helium（已携带历史摘要）",
    },
    next: { kind: "model_switch", fromLabel: "Gemini Helium", toLabel: "Gemini Neon" },
    nextChannelLabelWithModel: "Antigravity Hub · Gemini Neon",
  });
  assert.deepEqual(handoffThenModel, {
    action: "update",
    messageId: "sys2",
    text: "上下文交接：Pi · GPT-5 → Antigravity Hub · Gemini Neon（已携带历史摘要）",
  });
});

test("buildContextSeed 自动忽略 role=system 消息，不把交接/压缩灰字当助手正文注入", () => {
  const seed = buildContextSeed([
    {
      id: "u1",
      threadId: "t1",
      role: "user",
      text: "帮我修一下登录页",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: "2026-12-27T00:00:00Z",
    },
    {
      id: "s1",
      threadId: "t1",
      role: "system",
      text: "上下文交接：Pi · GPT-5 → Antigravity Hub · Gemini Neon（已携带历史摘要）",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: "2026-12-27T00:00:01Z",
    },
    {
      id: "a1",
      threadId: "t1",
      role: "assistant",
      text: "已完成修复。",
      thinking: null,
      toolCalls: [],
      attachments: [],
      usage: null,
      createdAt: "2026-12-27T00:00:02Z",
    },
  ]);
  assert.ok(seed);
  assert.ok(seed.includes("用户：帮我修一下登录页"));
  assert.ok(seed.includes("助手：已完成修复。"));
  assert.ok(!seed.includes("上下文交接："), "system 消息不应混入 contextSeed");
});

test("标签清理工具去掉冗余 provider 前缀并拼接渠道与模型", () => {
  assert.equal(cleanModelDisplayLabel({ modelId: "anthropic/claude-sonnet-4" }), "claude-sonnet-4");
  assert.equal(
    formatChannelEndpointLabel({
      channelName: "Claude Code",
      engine: "claude",
      modelName: "Claude Sonnet 4",
    }),
    "Claude Code · Claude Sonnet 4",
  );
  assert.equal(
    formatChannelEndpointLabel({
      channelName: "Claude Code",
      engine: "claude",
      modelName: "Claude Code",
    }),
    "Claude Code",
  );
});
