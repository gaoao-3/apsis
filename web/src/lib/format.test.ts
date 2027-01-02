import { describe, expect, it, vi } from "vitest";
import {
  copyTextToClipboard,
  extractArtifactRefs,
  formatBytes,
  formatElapsed,
  formatTokens,
  formatUsd,
  parsePairingInput,
  stripApsisDirectives,
  stripMarkdownForPreview,
} from "./format";

describe("format and pairing helpers", () => {
  it("parses pairing codes, deep links, and kc_ tokens", () => {
    expect(parsePairingInput("ABCDEF123456")).toEqual({
      kind: "pair-code",
      value: "ABCDEF123456",
    });

    expect(
      parsePairingInput("apsis://pair?url=http%3A%2F%2F127.0.0.1%3A3888%2F&code=XYZ987654321"),
    ).toEqual({
      kind: "pair-code",
      baseUrl: "http://127.0.0.1:3888",
      value: "XYZ987654321",
    });

    expect(parsePairingInput("kc_0123456789abcdef0123456789abcdef")).toEqual({
      kind: "token",
      value: "kc_0123456789abcdef0123456789abcdef",
    });

    expect(parsePairingInput("   ")).toBeNull();
  });

  it("extracts artifact refs and strips apsis-next directives cleanly", () => {
    const md = [
      "查看报告 [系统架构](apsis://artifact/art_demo1)",
      "<!--apsis-artifact: art_demo2-->",
      "<!--apsis-next: 继续优化终端体验-->",
      "<!--apsis-next: 提交到 Git-->",
    ].join("\n");

    expect(extractArtifactRefs(md)).toEqual([
      { id: "art_demo2", label: undefined },
      { id: "art_demo1", label: "系统架构" },
    ]);

    const stripped = stripApsisDirectives(md);
    expect(stripped.nextSteps).toEqual(["继续优化终端体验", "提交到 Git"]);
    expect(stripped.clean).not.toContain("apsis-next");
    expect(stripped.clean).not.toContain("apsis-artifact");
  });

  it("strips Markdown syntax cleanly for plain-text session previews", () => {
    const raw = "### 阶段总结\n全部 **57 个改动文件** 已核验，`git status` 干净，查看 [详情](file:///a.ts) 并按功能域拆成 **5 个提交**。";
    expect(stripMarkdownForPreview(raw)).toBe(
      "阶段总结 全部 57 个改动文件 已核验，git status 干净，查看 详情 并按功能域拆成 5 个提交。",
    );

    // Flattened single-line daemon snippets with mid-string headings, tables, and truncated bold
    expect(
      stripMarkdownForPreview("已查清原因： #### 1. 标签问题 ### 根因分析 | 步骤 | 结果 | |---|---| 去重胶囊 | Ch..."),
    ).toBe("已查清原因： 1. 标签问题 根因分析 步骤 结果 去重胶囊 Ch...");

    expect(
      stripMarkdownForPreview("已开启 bbr + **fq_code..."),
    ).toBe("已开启 bbr + fq_code...");

    // Preserve shell pipes and issue numbers like #42 when not a Markdown table/heading
    expect(
      stripMarkdownForPreview("修复 #42 并执行 ls | grep foo"),
    ).toBe("修复 #42 并执行 ls | grep foo");

    expect(stripMarkdownForPreview("")).toBe("");
  });

  it("formats tokens, usd, bytes, and elapsed durations", () => {
    expect(formatTokens(1_520_000)).toBe("1.52M");
    expect(formatTokens(42_300)).toBe("42.3K");
    expect(formatUsd(0.0042)).toBe("$0.0042");
    expect(formatUsd(12.345)).toBe("$12.35");
    expect(formatBytes(2048)).toBe("2.0 KB");
    expect(formatElapsed("2026-12-31T10:00:00.000Z", Date.parse("2026-12-31T10:03:09.000Z"))).toBe("3:09");
  });

  it("copies text via Clipboard API and falls back cleanly on insecure HTTP contexts", async () => {
    const origNav = globalThis.navigator;
    const origDoc = globalThis.document;
    try {
      const writeText = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(globalThis, "navigator", {
        value: { clipboard: { writeText } },
        configurable: true,
      });
      expect(await copyTextToClipboard("hello-secure")).toBe(true);
      expect(writeText).toHaveBeenCalledWith("hello-secure");

      // Simulate non-HTTPS LAN where navigator.clipboard is undefined
      Object.defineProperty(globalThis, "navigator", {
        value: {},
        configurable: true,
      });
      let appendedValue = "";
      let removed = false;
      const execCommand = vi.fn().mockReturnValue(true);
      const fakeTextarea = {
        value: "",
        style: {} as Record<string, string>,
        setAttribute: vi.fn(),
        focus: vi.fn(),
        select: vi.fn(),
        setSelectionRange: vi.fn(),
      };
      Object.defineProperty(globalThis, "document", {
        value: {
          body: {
            appendChild: vi.fn((el: typeof fakeTextarea) => {
              appendedValue = el.value;
            }),
            removeChild: vi.fn(() => {
              removed = true;
            }),
          },
          createElement: vi.fn(() => fakeTextarea),
          execCommand,
        },
        configurable: true,
      });
      expect(await copyTextToClipboard("hello-lan-http")).toBe(true);
      expect(appendedValue).toBe("hello-lan-http");
      expect(execCommand).toHaveBeenCalledWith("copy");
      expect(removed).toBe(true);
    } finally {
      Object.defineProperty(globalThis, "navigator", { value: origNav, configurable: true });
      Object.defineProperty(globalThis, "document", { value: origDoc, configurable: true });
    }
  });
});
