import { describe, expect, it } from "vitest";
import { computeFixedPopoverLayout } from "./popover";

describe("computeFixedPopoverLayout", () => {
  it("opens upward above composer button and clamps horizontally on 360px mobile viewports", () => {
    const layout = computeFixedPopoverLayout(
      { top: 720, left: 60, right: 200, bottom: 752, width: 140, height: 32 },
      { width: 360, height: 800 },
      { placement: "top", preferredWidth: 320, margin: 12, gap: 8 },
    );
    expect(layout.width).toBe(320);
    expect(layout.left).toBe(28); // 360 - 320 - 12 = 28 (clamped so it never overflows right edge)
    expect(layout.bottom).toBe(88); // 800 - 720 + 8
    expect(layout.top).toBeUndefined();
    expect(layout.maxHeight).toBeGreaterThanOrEqual(300);
  });

  it("shrinks width cleanly on ultra-narrow 320px viewports", () => {
    const layout = computeFixedPopoverLayout(
      { top: 600, left: 48, right: 160, bottom: 632, width: 112, height: 32 },
      { width: 320, height: 680 },
      { placement: "top", preferredWidth: 320, margin: 12, gap: 8 },
    );
    expect(layout.width).toBe(296);
    expect(layout.left).toBe(12);
    expect(layout.bottom).toBe(88);
  });

  it("flips below anchor if insufficient space above", () => {
    const layout = computeFixedPopoverLayout(
      { top: 60, left: 24, right: 160, bottom: 92, width: 136, height: 32 },
      { width: 1024, height: 768 },
      { placement: "top", preferredWidth: 320, margin: 12, gap: 8 },
    );
    expect(layout.top).toBe(100);
    expect(layout.bottom).toBeUndefined();
  });
});
