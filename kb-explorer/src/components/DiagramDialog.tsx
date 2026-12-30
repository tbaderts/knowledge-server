import { useCallback, useEffect, useRef, useState } from 'react';
import { Download, Maximize, X, ZoomIn, ZoomOut } from 'lucide-react';
import { FIT, MAX_SCALE, MIN_SCALE, STEP, zoomAt, type View } from '../okf/zoom';

interface DiagramDialogProps {
  /** The drawn diagram, as the page shows it. */
  html: { __html: string };
  onLinkClick: (e: React.MouseEvent) => void;
  onDownload: () => void;
  downloadError?: string;
  onClose: () => void;
}

/** How far (px) a press moves before it is a drag; below it, it stays a click, which can open a link. */
const DRAG_THRESHOLD = 4;

const TOOL_BUTTON = 'rounded-sm p-1.5 text-muted hover:bg-overlay hover:text-strong disabled:opacity-40';

/** A diagram in almost the whole window: fitted at first, zoomed by wheel, buttons and keys, moved by dragging. */
export default function DiagramDialog({ html, onLinkClick, onDownload, downloadError, onClose }: DiagramDialogProps) {
  const [view, setView] = useState<View>(FIT);
  const dialogRef = useRef<HTMLDialogElement>(null);
  const paneRef = useRef<HTMLDivElement>(null);
  const drag = useRef<{ pointerId: number; x: number; y: number } | null>(null);
  const dragged = useRef(false);

  const zoomBy = useCallback((factor: number) => {
    const { width, height } = paneRef.current!.getBoundingClientRect();
    setView((v) => zoomAt(v, v.scale * factor, width / 2, height / 2));
  }, []);

  useEffect(() => {
    const dialog = dialogRef.current!;
    if (!dialog.open) dialog.showModal();
    // Back may hide the pane this dialog is in; a modal dialog that is open but hidden blocks the page
    const close = () => dialog.close();
    window.addEventListener('popstate', close);
    return () => window.removeEventListener('popstate', close);
  }, []);

  // On the window, before all other listeners: after a click on the diagram the focus is not in the
  // dialog, and the page's shortcuts must not see the keys.
  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      e.stopPropagation();
      if (e.ctrlKey || e.metaKey || e.altKey) return; // the browser's own zoom
      if (e.key === '+' || e.key === '=') zoomBy(STEP);
      else if (e.key === '-' || e.key === '_') zoomBy(1 / STEP);
      else if (e.key === '0') setView(FIT);
      else return;
      e.preventDefault();
    };
    window.addEventListener('keydown', onKeyDown, true);
    return () => window.removeEventListener('keydown', onKeyDown, true);
  }, [zoomBy]);

  // React's wheel listeners are passive and cannot keep the page from scrolling
  useEffect(() => {
    const pane = paneRef.current!;
    const onWheel = (e: WheelEvent) => {
      e.preventDefault();
      const { left, top } = pane.getBoundingClientRect();
      const factor = Math.exp(-e.deltaY * 0.0015);
      setView((v) => zoomAt(v, v.scale * factor, e.clientX - left, e.clientY - top));
    };
    pane.addEventListener('wheel', onWheel, { passive: false });
    return () => pane.removeEventListener('wheel', onWheel);
  }, []);

  const onPointerDown = (e: React.PointerEvent) => {
    if (!e.isPrimary) return; // a second finger
    dragged.current = false;
    drag.current = e.button === 0 ? { pointerId: e.pointerId, x: e.clientX, y: e.clientY } : null;
  };
  const onPointerMove = (e: React.PointerEvent) => {
    if (drag.current?.pointerId !== e.pointerId) return;
    if (!(e.buttons & 1)) {
      drag.current = null; // its release was not seen, for example because a context menu opened
      return;
    }
    const dx = e.clientX - drag.current.x;
    const dy = e.clientY - drag.current.y;
    if (!dragged.current) {
      if (Math.hypot(dx, dy) < DRAG_THRESHOLD) return;
      dragged.current = true;
      // the drag goes on outside the pane
      paneRef.current!.setPointerCapture?.(e.pointerId);
    }
    drag.current = { pointerId: e.pointerId, x: e.clientX, y: e.clientY };
    setView((v) => ({ ...v, x: v.x + dx, y: v.y + dy }));
  };
  const endDrag = (e: React.PointerEvent) => {
    if (drag.current?.pointerId === e.pointerId) drag.current = null;
  };
  const onPointerLeave = (e: React.PointerEvent) => {
    // a press that is not a drag yet has no capture, so its release outside is never seen
    if (!dragged.current) endDrag(e);
  };
  const onClickCapture = (e: React.MouseEvent) => {
    // the click that ends a drag; one from the keyboard has no `detail`
    if (!dragged.current || e.detail === 0) return;
    e.preventDefault();
    e.stopPropagation();
  };

  return (
    <dialog
      ref={dialogRef}
      aria-label="Diagram"
      onClose={onClose}
      className="m-auto h-[94vh] max-h-none w-[96vw] max-w-none flex-col overflow-hidden rounded-md border border-border-strong bg-surface text-text outline-none! backdrop:bg-scrim open:flex"
    >
      <div className="flex items-center gap-1 border-b border-border px-3 py-1.5">
        {downloadError && <span role="alert" className="text-sm text-danger">{downloadError}</span>}
        <button type="button" className={`${TOOL_BUTTON} ml-auto`} aria-label="Zoom out" title="Zoom out (-)" onClick={() => zoomBy(1 / STEP)} disabled={view.scale <= MIN_SCALE}>
          <ZoomOut className="h-4 w-4" />
        </button>
        <span data-testid="zoom-level" aria-live="polite" className="w-14 text-center text-sm text-muted tabular-nums">{`${Math.round(view.scale * 100)} %`}</span>
        <button type="button" className={TOOL_BUTTON} aria-label="Zoom in" title="Zoom in (+)" onClick={() => zoomBy(STEP)} disabled={view.scale >= MAX_SCALE}>
          <ZoomIn className="h-4 w-4" />
        </button>
        <button type="button" className={TOOL_BUTTON} aria-label="Fit to window" title="Fit to window (0)" onClick={() => setView(FIT)}>
          <Maximize className="h-4 w-4" />
        </button>
        <button type="button" className={TOOL_BUTTON} aria-label="Download as SVG" title="Download as SVG" onClick={onDownload}>
          <Download className="h-4 w-4" />
        </button>
        <button type="button" className={TOOL_BUTTON} aria-label="Close" title="Close (Esc)" onClick={() => dialogRef.current!.close()}>
          <X className="h-4 w-4" />
        </button>
      </div>
      <div
        ref={paneRef}
        data-testid="diagram-pane"
        className="relative min-h-0 flex-1 cursor-grab touch-none overflow-hidden select-none active:cursor-grabbing"
        onPointerDown={onPointerDown}
        onPointerMove={onPointerMove}
        onPointerUp={endDrag}
        onPointerCancel={endDrag}
        onPointerLeave={onPointerLeave}
        onDragStart={(e) => e.preventDefault()}
        onClickCapture={onClickCapture}
        onClick={onLinkClick}
        onDoubleClick={() => setView(FIT)}
      >
        <div
          className="absolute inset-0 origin-top-left p-4 [&>svg]:h-full [&>svg]:w-full [&>svg]:max-w-none!"
          style={{ transform: `translate(${view.x}px, ${view.y}px) scale(${view.scale})` }}
          dangerouslySetInnerHTML={html}
        />
      </div>
    </dialog>
  );
}
