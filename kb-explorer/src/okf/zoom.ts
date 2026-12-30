// Zoom and position of an expanded diagram, relative to the view in which it fits its pane.

export interface View {
  /** 1 is the fitted size. */
  scale: number;
  x: number;
  y: number;
}

export const FIT: View = { scale: 1, x: 0, y: 0 };
export const MIN_SCALE = 0.2;
export const MAX_SCALE = 10;
/** What one press of a button or a key zooms by. */
export const STEP = 1.25;

/** The view at `scale`, within the limits, with the pane's point (px, py) still showing the same part of the diagram. */
export function zoomAt(view: View, scale: number, px: number, py: number): View {
  const next = Math.min(MAX_SCALE, Math.max(MIN_SCALE, scale));
  const ratio = next / view.scale;
  return { scale: next, x: px - (px - view.x) * ratio, y: py - (py - view.y) * ratio };
}
