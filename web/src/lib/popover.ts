export interface PopoverRect {
  top: number;
  left: number;
  right: number;
  bottom: number;
  width: number;
  height: number;
}

export interface PopoverViewport {
  width: number;
  height: number;
}

export interface ComputedPopoverStyle {
  left: number;
  width: number;
  maxHeight: number;
  top?: number;
  bottom?: number;
}

/**
 * Computes viewport-clamped `position: fixed` coordinates for a portaled popover
 * so it is never clipped by parent `overflow: hidden` or `backdrop-filter` boxes
 * and never overflows narrow mobile viewports.
 */
export function computeFixedPopoverLayout(
  anchor: PopoverRect,
  viewport: PopoverViewport,
  options: {
    placement?: "top" | "bottom";
    preferredWidth?: number;
    margin?: number;
    gap?: number;
  } = {},
): ComputedPopoverStyle {
  const placement = options.placement ?? "top";
  const margin = options.margin ?? 12;
  const gap = options.gap ?? 8;
  const preferredWidth = options.preferredWidth ?? 320;

  const width = Math.max(200, Math.min(preferredWidth, Math.max(200, viewport.width - margin * 2)));
  const maxLeft = Math.max(margin, viewport.width - width - margin);
  const rawLeft = placement === "top" ? anchor.left : anchor.right - width;
  const left = Math.min(maxLeft, Math.max(margin, rawLeft));

  if (placement === "top") {
    const spaceAbove = anchor.top - gap - margin;
    const spaceBelow = viewport.height - anchor.bottom - gap - margin;
    if (spaceAbove >= 180 || spaceAbove >= spaceBelow) {
      return {
        left,
        width,
        bottom: Math.max(margin, viewport.height - anchor.top + gap),
        maxHeight: Math.max(160, Math.min(460, spaceAbove)),
      };
    }
    return {
      left,
      width,
      top: Math.max(margin, anchor.bottom + gap),
      maxHeight: Math.max(160, Math.min(460, spaceBelow)),
    };
  }

  const spaceBelow = viewport.height - anchor.bottom - gap - margin;
  return {
    left,
    width,
    top: Math.max(margin, anchor.bottom + gap),
    maxHeight: Math.max(160, Math.min(460, spaceBelow)),
  };
}
