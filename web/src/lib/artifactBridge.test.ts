import { describe, expect, it } from "vitest";
import { injectApsisArtifactBridge } from "./artifactBridge";

describe("artifactBridge", () => {
  it("injects Motion Kit CSS and window.apsis postMessage bridge into full HTML documents", () => {
    const raw = `<!doctype html><html><head><title>Demo</title></head><body><button onclick="window.apsis.sendAction('go')">Go</button></body></html>`;
    const bridged = injectApsisArtifactBridge(raw, {
      artifactId: "art_abc123",
      version: 3,
      theme: "dark",
      bridgeToken: "tok_xyz",
      initialState: { filter: "open", count: 4 },
    });

    expect(bridged).toContain('id="apsis-motion-kit"');
    expect(bridged).toContain("window.apsis=");
    expect(bridged).toContain("bridgeToken:tok");
    expect(bridged).toContain('"tok_xyz"');
    expect(bridged).toContain('"art_abc123"');
    expect(bridged).toContain('"filter":"open"');
    expect(bridged).toContain("<title>Demo</title>");
    // Ensures script tags inside initialState cannot break out of inline script
    const xss = injectApsisArtifactBridge("<p>hi</p>", {
      artifactId: "art_xss",
      version: 1,
      theme: "light",
      bridgeToken: "tok_1",
      initialState: { danger: "</script><script>alert(1)</script>" },
    });
    expect(xss).not.toContain("</script><script>alert(1)");
    expect(xss).toContain("\\u003c/script\\u003e");
  });

  it("wraps bare HTML fragments with a full responsive document shell", () => {
    const out = injectApsisArtifactBridge("<div>Hello</div>", {
      artifactId: "art_frag",
      version: 1,
      theme: "light",
      bridgeToken: "tok_frag",
    });
    expect(out).toMatch(/^<!doctype html><html><head>/i);
    expect(out).toContain("<div>Hello</div>");
    expect(out).toContain('content="light"');
  });
});
