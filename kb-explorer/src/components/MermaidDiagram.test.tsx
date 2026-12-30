import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react';
import mermaid from 'mermaid';
import CodeBlock from './CodeBlock';
import MermaidDiagram from './MermaidDiagram';
import { stubDialog } from './dialogStub';
import { saveFile, toSvgFile } from '../utils/diagramFile';

vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn() } }));
vi.mock('../utils/diagramFile', async (original) => {
  const { toSvgFile } = await original<typeof import('../utils/diagramFile')>();
  return { toSvgFile: vi.fn(toSvgFile), saveFile: vi.fn() };
});
const draw = vi.mocked(mermaid.render);
const drawn = (name: string) => ({ svg: `<svg data-testid="${name}"></svg>`, diagramType: 'flowchart' });

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('MermaidDiagram', () => {
  it('a diagram that cannot be drawn shows the error and its source', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    draw.mockRejectedValue(new Error('Parse error on line 2'));
    render(<MermaidDiagram chart={'flowchart LR\n  A -->'} />);
    expect(await screen.findByText('Parse error on line 2')).toBeTruthy();
    expect(screen.getByLabelText('Diagram source').textContent).toBe('flowchart LR\n  A -->');
    // Mermaid would otherwise leave an error element at the end of the page
    expect(vi.mocked(mermaid.initialize).mock.calls[0][0]).toMatchObject({ suppressErrorRendering: true });
  });

  it('a valid diagram after an invalid one is drawn', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    draw.mockRejectedValueOnce(new Error('Parse error')).mockResolvedValueOnce(drawn('valid'));
    const { rerender } = render(<MermaidDiagram chart="broken" />);
    await screen.findByText('Parse error');
    rerender(<MermaidDiagram chart="valid" />);
    expect(await screen.findByTestId('valid')).toBeTruthy();
    expect(screen.queryByText('Parse error')).toBeNull();
  });

  it('a result for an earlier chart is ignored', async () => {
    let finishFirst = () => {};
    draw
      .mockImplementationOnce(() => new Promise((resolve) => (finishFirst = () => resolve(drawn('first')))))
      .mockResolvedValueOnce(drawn('second'));
    const { rerender } = render(<MermaidDiagram chart="first" />);
    rerender(<MermaidDiagram chart="second" />);
    await screen.findByTestId('second');
    await act(async () => finishFirst());
    expect(screen.queryByTestId('first')).toBeNull();
  });

  it('diagrams are drawn with the strict security level', async () => {
    draw.mockResolvedValue(drawn('safe'));
    render(<MermaidDiagram chart="flowchart LR" />);
    await waitFor(() => expect(mermaid.initialize).toHaveBeenCalled());
    expect(vi.mocked(mermaid.initialize).mock.calls[0][0]).toMatchObject({ securityLevel: 'strict' });
  });

  it('a web link in a diagram opens in a new tab, any other link does nothing', async () => {
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    draw.mockResolvedValue({ svg: '<svg><a href="https://example.org/a"><text>web</text></a><a href="sample/a.md"><text>path</text></a></svg>', diagramType: 'flowchart' });
    render(<MermaidDiagram chart="flowchart LR" />);
    for (const name of ['web', 'path']) {
      const click = createEvent.click(await screen.findByText(name));
      fireEvent(screen.getByText(name), click);
      expect(click.defaultPrevented).toBe(true); // the page, and with it the conversation, stays
    }
    expect(open.mock.calls).toEqual([['https://example.org/a', '_blank', 'noopener,noreferrer']]);
  });

  const button = (name: string) => screen.queryByRole('button', { name });
  const dialog = () => document.querySelector('dialog');

  it('the button and a double click expand the diagram, closing returns the focus to the button', async () => {
    stubDialog();
    draw.mockResolvedValue(drawn('loans'));
    render(<MermaidDiagram chart="flowchart LR" />);
    const diagram = await screen.findByTestId('loans');
    for (const expand of [() => fireEvent.click(button('Expand diagram')!), () => fireEvent.doubleClick(diagram)]) {
      expect(dialog()).toBeNull();
      expand();
      expect(dialog()!.open).toBe(true);
      expect(dialog()!.querySelector('[data-testid="loans"]')).toBeTruthy();
      dialog()!.close(); // as Esc does
      await waitFor(() => expect(dialog()).toBeNull());
      expect(document.activeElement).toBe(button('Expand diagram'));
    }
    expect(draw).toHaveBeenCalledTimes(1);
  });

  it('a double click on a link does not expand, and a link in the dialog opens a new tab', async () => {
    stubDialog();
    const open = vi.spyOn(window, 'open').mockReturnValue(null);
    draw.mockResolvedValue({ svg: '<svg><a href="https://example.org/a"><text>web</text></a></svg>', diagramType: 'flowchart' });
    render(<MermaidDiagram chart="flowchart LR" />);
    fireEvent.doubleClick(await screen.findByText('web'));
    expect(dialog()).toBeNull();
    fireEvent.click(button('Expand diagram')!);
    fireEvent.click(dialog()!.querySelector('text')!);
    expect(open.mock.calls).toEqual([['https://example.org/a', '_blank', 'noopener,noreferrer']]);
  });

  it('a diagram that is being drawn or cannot be drawn has no Expand and no Download', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    let fail = () => {};
    draw.mockImplementationOnce(() => new Promise((_, reject) => (fail = () => reject(new Error('Parse error')))));
    render(<MermaidDiagram chart="flowchart LR" />);
    const none = () => expect([button('Expand diagram'), button('Download as SVG')]).toEqual([null, null]);
    none();
    await act(async () => fail());
    await screen.findByText('Parse error');
    none();
  });

  const SIZED = '<svg data-testid="page" viewBox="0 0 40 20"><text>Loan</text></svg>';

  it('Download as SVG saves the drawing of the page, also from the dialog', async () => {
    stubDialog();
    draw.mockResolvedValue({ svg: SIZED, diagramType: 'flowchart' });
    render(<MermaidDiagram chart="flowchart LR" />);
    const page = await screen.findByTestId('page');
    fireEvent.click(button('Download as SVG')!);
    fireEvent.click(button('Expand diagram')!);
    fireEvent.click(dialog()!.querySelector('[aria-label="Download as SVG"]')!);
    expect(saveFile).toHaveBeenCalledTimes(2);
    for (const [name, file, type] of vi.mocked(saveFile).mock.calls) {
      expect([name, type]).toEqual(['diagram.svg', 'image/svg+xml']);
      expect(file).toContain('<text>Loan</text>');
      expect(file).toContain('width="40"');
    }
    // the dialog's copy is zoomed, so labels are measured in the page; a second drawing could differ
    expect(vi.mocked(toSvgFile).mock.calls.map(([svg]) => svg)).toEqual([page, page]);
    expect(draw).toHaveBeenCalledTimes(1);
  });

  it('a diagram that cannot be exported says why, at the diagram and in the dialog, until the next try', async () => {
    stubDialog();
    vi.spyOn(console, 'error').mockImplementation(() => {});
    draw.mockResolvedValue({ svg: SIZED.replace('viewBox', 'data-none'), diagramType: 'flowchart' });
    render(<MermaidDiagram chart="flowchart LR" />);
    const page = await screen.findByTestId('page');
    fireEvent.click(button('Download as SVG')!);
    expect(screen.getByRole('alert').textContent).toBe('The diagram could not be exported: its drawing has no size');
    expect(saveFile).not.toHaveBeenCalled();
    fireEvent.click(button('Expand diagram')!);
    expect(dialog()!.querySelector('[role="alert"]')!.textContent).toContain('its drawing has no size');
    page.setAttribute('viewBox', '0 0 40 20');
    fireEvent.click(dialog()!.querySelector('[aria-label="Download as SVG"]')!);
    expect(saveFile).toHaveBeenCalledTimes(1);
    expect(screen.queryAllByRole('alert')).toEqual([]);
  });

  it('a diagram that takes the place of another starts anew: not expanded, no export error', async () => {
    // Back to another document: a browser lets React show it before the dialog hears of `popstate`
    stubDialog();
    draw.mockImplementation(async (_, chart) => drawn(chart));
    const block = (chart: string) => <CodeBlock className="language-mermaid">{chart}</CodeBlock>;
    const { rerender } = render(block('second'));
    await screen.findByTestId('second');
    vi.spyOn(console, 'error').mockImplementation(() => {});
    fireEvent.click(button('Download as SVG')!); // it has no size
    await screen.findByRole('alert');
    fireEvent.click(button('Expand diagram')!);
    for (const chart of ['first', 'second']) {
      rerender(block(chart));
      await screen.findByTestId(chart);
      expect(dialog()).toBeNull();
      expect(screen.queryByRole('alert')).toBeNull();
    }
  });
});
