import { afterEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, createEvent, fireEvent, render, screen, waitFor } from '@testing-library/react';
import mermaid from 'mermaid';
import MermaidDiagram from './MermaidDiagram';

vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn() } }));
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
});
