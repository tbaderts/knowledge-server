import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react';
import DiagramDialog from './DiagramDialog';
import { stubDialog } from './dialogStub';

const HTML = { __html: '<svg><a href="https://example.org/shelf"><text>Shelf</text></a></svg>' };
const onClose = vi.fn();
const onLinkClick = vi.fn();
const onDownload = vi.fn();

const pane = () => screen.getByTestId('diagram-pane');
const transform = () => (pane().firstElementChild as HTMLElement).style.transform;
const level = () => screen.getByTestId('zoom-level').textContent;
const press = (name: string) => fireEvent.click(screen.getByRole('button', { name }));
/** jsdom has no PointerEvent; a mouse event of that name has all the pane uses but the pointer's id. */
const pointer = (type: string, x: number, y: number, target: Element = pane(), finger = 1) =>
  fireEvent(target, Object.assign(new MouseEvent(type, { bubbles: true, button: 0, buttons: 1, clientX: x, clientY: y }), { pointerId: finger, isPrimary: finger === 1 }));
/** A click of the pointer; one of the keyboard has `detail` 0. */
const clickOf = (element: Element) => createEvent.click(element, { detail: 1 });

beforeEach(() => {
  stubDialog();
  render(<DiagramDialog html={HTML} onLinkClick={onLinkClick} onDownload={onDownload} onClose={onClose} />);
  pane().getBoundingClientRect = () => ({ left: 10, top: 20, width: 800, height: 400 }) as DOMRect;
});
afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('DiagramDialog', () => {
  it('opens as a modal dialog with the fitted diagram', () => {
    expect((screen.getByRole('dialog', { name: 'Diagram' }) as HTMLDialogElement).open).toBe(true);
    expect(screen.getByText('Shelf')).toBeTruthy();
    expect(level()).toBe('100 %');
    expect(transform()).toBe('translate(0px, 0px) scale(1)');
  });

  it('buttons and keys zoom around the centre, 0 and "Fit to window" restore the fit', () => {
    press('Zoom in');
    expect(level()).toBe('125 %');
    expect(transform()).toBe('translate(-100px, -50px) scale(1.25)');
    press('Fit to window');
    expect(transform()).toBe('translate(0px, 0px) scale(1)');
    press('Zoom out');
    expect(level()).toBe('80 %');
    // the focus can be on the page's body after a click on the diagram
    fireEvent.keyDown(document.body, { key: '0' });
    expect(level()).toBe('100 %');
    fireEvent.keyDown(document.body, { key: '+' });
    expect(level()).toBe('125 %');
    fireEvent.keyDown(document.body, { key: '-' });
    fireEvent.keyDown(document.body, { key: '-' });
    expect(level()).toBe('80 %');
  });

  it("leaves the browser's own zoom keys alone", () => {
    const key = createEvent.keyDown(document.body, { key: '+', ctrlKey: true });
    fireEvent(document.body, key);
    expect(key.defaultPrevented).toBe(false);
    expect(level()).toBe('100 %');
  });

  it('stops at 20 % and 1000 %', () => {
    for (let i = 0; i < 12; i++) fireEvent.keyDown(document.body, { key: '+' });
    expect(level()).toBe('1000 %');
    expect((screen.getByRole('button', { name: 'Zoom in' }) as HTMLButtonElement).disabled).toBe(true);
    for (let i = 0; i < 20; i++) fireEvent.keyDown(document.body, { key: '-' });
    expect(level()).toBe('20 %');
    expect((screen.getByRole('button', { name: 'Zoom out' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('the wheel zooms at the cursor and does not scroll the page', () => {
    const wheel = createEvent.wheel(pane(), { deltaY: -Math.log(2) / 0.0015, clientX: 110, clientY: 70 });
    fireEvent(pane(), wheel);
    expect(wheel.defaultPrevented).toBe(true);
    expect(level()).toBe('200 %');
    expect(transform()).toBe('translate(-100px, -50px) scale(2)');
  });

  it('dragging moves the diagram and does not open a link', () => {
    const link = screen.getByText('Shelf');
    pointer('pointerdown', 100, 100, link);
    pointer('pointermove', 102, 101);
    expect(transform()).toBe('translate(0px, 0px) scale(1)'); // still a click
    pointer('pointermove', 130, 90);
    pointer('pointermove', 150, 80);
    expect(transform()).toBe('translate(50px, -20px) scale(1)');
    pointer('pointerup', 150, 80);
    const click = clickOf(link);
    fireEvent(link, click);
    expect(onLinkClick).not.toHaveBeenCalled();
    expect(click.defaultPrevented).toBe(true); // the browser does not follow it either
    pointer('pointermove', 300, 300);
    expect(transform()).toBe('translate(50px, -20px) scale(1)');

    pointer('pointerdown', 150, 80, link);
    pointer('pointerup', 150, 80, link);
    fireEvent(link, clickOf(link));
    expect(onLinkClick).toHaveBeenCalledTimes(1);
  });

  it('a press whose release never came does not hold on to the diagram', () => {
    // for example Ctrl with a click on macOS, which opens the context menu
    pointer('pointerdown', 100, 100);
    fireEvent(pane(), Object.assign(new MouseEvent('pointermove', { bubbles: true, buttons: 0, clientX: 180, clientY: 100 }), { pointerId: 1, isPrimary: true }));
    expect(transform()).toBe('translate(0px, 0px) scale(1)');
  });

  it('after a drag a link still opens from the keyboard', () => {
    pointer('pointerdown', 100, 100);
    pointer('pointermove', 150, 100);
    pointer('pointerup', 150, 100);
    fireEvent.click(screen.getByText('Shelf')); // Enter on the link
    expect(onLinkClick).toHaveBeenCalledTimes(1);
  });

  it('a second finger does not move the diagram', () => {
    pointer('pointerdown', 100, 100);
    pointer('pointermove', 120, 100);
    pointer('pointerdown', 400, 100, pane(), 2);
    pointer('pointermove', 420, 100, pane(), 2);
    pointer('pointerup', 420, 100, pane(), 2);
    pointer('pointermove', 130, 100);
    expect(transform()).toBe('translate(30px, 0px) scale(1)');
  });

  it('a double click fits the diagram', () => {
    press('Zoom in');
    fireEvent.doubleClick(pane());
    expect(level()).toBe('100 %');
  });

  it('Close and Back close it, Download is passed on', async () => {
    press('Download as SVG');
    expect(onDownload).toHaveBeenCalledTimes(1);
    expect(onClose).not.toHaveBeenCalled();
    press('Close');
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(1));
    document.querySelector('dialog')!.showModal();
    fireEvent.popState(window);
    expect(document.querySelector('dialog')!.open).toBe(false);
    await waitFor(() => expect(onClose).toHaveBeenCalledTimes(2));
  });
});
