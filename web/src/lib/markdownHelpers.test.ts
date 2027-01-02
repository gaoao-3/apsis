import { describe, expect, it } from "vitest";
import {
  applyAtMentionReplacement,
  escapeHtmlBasic,
  extractAtMentionAtCursor,
  scopeSvgIds,
} from "./markdownHelpers";

describe("markdownHelpers", () => {
  it("scopes SVG ids and all internal url()/href references without colliding", () => {
    const raw = `<svg viewBox="0 0 100 100"><defs><linearGradient id="grad1"><stop offset="0%"/></linearGradient><clipPath id="clipA"><rect width="50" height="50"/></clipPath></defs><rect fill="url(#grad1)" clip-path="url('#clipA')"/><use xlink:href="#grad1" href="#clipA"/></svg>`;
    const out1 = scopeSvgIds(raw, "md1_s1");
    const out2 = scopeSvgIds(raw, "md1_s2");

    expect(out1).toContain('id="md1_s1_grad1"');
    expect(out1).toContain('fill="url(#md1_s1_grad1)"');
    expect(out1).toContain("clip-path=\"url('#md1_s1_clipA')\"");
    expect(out1).toContain('xlink:href="#md1_s1_grad1"');
    expect(out1).toContain('href="#md1_s1_clipA"');
    expect(out1).not.toEqual(out2);
    expect(out2).toContain('id="md1_s2_grad1"');
  });

  it("extracts @mention queries at arbitrary cursor positions including bare @", () => {
    // Bare @ at start
    expect(extractAtMentionAtCursor("@", 1)).toEqual({ query: "", start: 0, end: 1 });

    // Bare @ mid-sentence before trailing text
    const text = "请检查 @ 和后面的逻辑";
    const span = extractAtMentionAtCursor(text, 5);
    expect(span).toEqual({ query: "", start: 4, end: 5 });

    // Mid-sentence partial path at cursor
    const text2 = "帮我对比 @src/lib/ws 和 App.tsx 的差异";
    const cursor2 = text2.indexOf(" 和");
    const span2 = extractAtMentionAtCursor(text2, cursor2);
    expect(span2).toEqual({ query: "src/lib/ws", start: 5, end: cursor2 });

    const applied = applyAtMentionReplacement(text2, span2!, "web/src/lib/ws.ts");
    expect(applied.text).toBe("帮我对比 @web/src/lib/ws.ts  和 App.tsx 的差异");
    expect(applied.nextCursor).toBe(5 + "@web/src/lib/ws.ts ".length);

    // Email address should NOT trigger @mention
    expect(extractAtMentionAtCursor("user@example.com", 16)).toBeNull();
  });

  it("escapes HTML safely for streaming code fallback", () => {
    expect(escapeHtmlBasic('<script>alert("x")</script>')).toBe(
      "&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;",
    );
  });
});
