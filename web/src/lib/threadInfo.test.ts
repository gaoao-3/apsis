import { describe, expect, it } from "vitest";
import {
  buildThreadMarkdownExport,
  formatFriendlyModelName,
  formatThreadStatsLine,
  resolveEffectiveMessageCount,
  resolveThreadEngineLabel,
  resolveThreadPrimaryPath,
  resolveThreadSessionId,
  resolveThreadStatusMeta,
  resolveThreadThinkingLabel,
} from "./threadInfo";

describe("threadInfo helpers", () => {
  it("resolves primary path preferring worktreePath over cwd", () => {
    expect(
      resolveThreadPrimaryPath({
        cwd: "/repo/keycode",
        worktreePath: "/home/hina/.keycode/worktrees/keycode-3af7441f",
      }),
    ).toBe("/home/hina/.keycode/worktrees/keycode-3af7441f");

    expect(resolveThreadPrimaryPath({ cwd: "/repo/keycode", worktreePath: "   " })).toBe("/repo/keycode");
  });

  it("formats engine, thinking, status, session id, stats line, and markdown export", () => {
    expect(resolveThreadEngineLabel({ channelId: "agy-hub", engine: "agy" })).toBe("Antigravity Hub");
    expect(resolveThreadEngineLabel({ channelId: "pi", engine: "pi" })).toBe("Pi Coding Agent");
    expect(resolveThreadThinkingLabel("xhigh")).toBe("极高");
    expect(resolveThreadThinkingLabel("off")).toBe("关闭");

    expect(resolveThreadStatusMeta({ status: "running", lastError: null, archivedAt: null })).toEqual({
      label: "运行中",
      tone: "running",
    });
    expect(resolveThreadStatusMeta({ status: "idle", lastError: null, archivedAt: "2027-01-01T00:00:00Z" })).toEqual({
      label: "已归档",
      tone: "archived",
    });

    expect(resolveThreadSessionId({ id: "t-1", agySessionId: "agy-999" })).toBe("agy-999");
    expect(resolveThreadSessionId({ id: "t-1", agySessionId: null })).toBe("t-1");

    expect(
      formatThreadStatsLine(
        24,
        { contextPercent: 52.6, turnCacheHitRate: 98.8, cumulativeCacheHitRate: 91 },
        null,
      ),
    ).toBe("24 条消息 · 上下文 53% · 缓存 99%");
    expect(formatThreadStatsLine(3, null, { contextPercent: 0, cacheHitRate: 0 })).toBe("3 条消息");

    const md = buildThreadMarkdownExport(
      {
        title: "测试导出",
        projectName: "keycode",
        branch: "kc/wt-77f4",
        worktreePath: "/wt/1",
        cwd: "/repo",
        engine: "agy",
        channelId: "agy-hub",
        modelId: "gemini-4-neon",
      },
      [
        { role: "user", text: "你好", createdAt: "2027-01-02T00:00:00Z" },
        { role: "assistant", text: "你好！已完成。", createdAt: "2027-01-02T00:00:01Z" },
      ],
    );
    expect(md).toContain("# 测试导出");
    expect(md).toContain("路径：`/wt/1`");
    expect(md).toContain("## 用户\n\n你好");
    expect(md).toContain("## 助手\n\n你好！已完成。");
  });

  it("formats friendly model names before catalog arrives and prefers totalMessages over paged length", () => {
    expect(formatFriendlyModelName("gemini-4-neon", [])).toBe("Gemini Neon");
    expect(formatFriendlyModelName("gemini-4-neon-xhigh", [])).toBe("Gemini Neon");
    expect(formatFriendlyModelName("claude-opus-5-5", [{ id: "claude-opus-5-5", name: "claude-opus-5-5" }])).toBe(
      "Claude Opus 5.5",
    );
    expect(
      formatFriendlyModelName("custom-model", [{ id: "custom-model", name: "Custom Super" }]),
    ).toBe("Custom Super");
    expect(formatFriendlyModelName(null, [])).toBe("默认模型");

    expect(resolveEffectiveMessageCount(80, 169)).toBe(169);
    expect(resolveEffectiveMessageCount(81, 80)).toBe(81);
    expect(resolveEffectiveMessageCount(12, undefined)).toBe(12);
  });
});
