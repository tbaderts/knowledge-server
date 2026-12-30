import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import DocumentViewer from './DocumentViewer';
import { kbApi } from '../services/api';

vi.mock('../services/api', () => ({
  kbApi: {
    listDocuments: vi.fn(async () => []),
    readDocument: vi.fn(),
    getLinks: vi.fn(async () => ({ outgoing: [], backlinks: [] })),
    getRelations: vi.fn(async () => ({ names: [], outgoing: [], incoming: [] })),
    listSections: vi.fn(async () => []),
  },
}));
vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn(async () => ({ svg: '<svg></svg>' })) } }));

const PATH = 'sample/domain/model/loan-state.md';
const CONTENT = [
  '# Loan State',
  '',
  '| From | Event | To |',
  '|---|---|---|',
  '| ACTIVE | expire | OVERDUE |',
  '| OVERDUE | return | RETURNED |',
  '',
  'Old name: ~~ON_LOAN~~.',
  '',
  '- [x] checked out',
  '- [ ] returned',
].join('\n');

function renderViewer(content = CONTENT) {
  vi.mocked(kbApi.readDocument).mockResolvedValue({ path: PATH, content, totalLength: content.length, from: 0, to: content.length });
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <DocumentViewer selectedDoc={PATH} onSelectDoc={vi.fn()} />
    </QueryClientProvider>,
  );
}

afterEach(cleanup);

describe('DocumentViewer GitHub-flavoured Markdown', () => {
  it('renders a Markdown table as a table', async () => {
    renderViewer();
    const table = await screen.findByRole('table');
    expect(within(table).getAllByRole('columnheader').map((th) => th.textContent)).toEqual(['From', 'Event', 'To']);
    const rows = within(table).getAllByRole('row').slice(1).map((tr) => within(tr).getAllByRole('cell').map((td) => td.textContent));
    expect(rows).toEqual([
      ['ACTIVE', 'expire', 'OVERDUE'],
      ['OVERDUE', 'return', 'RETURNED'],
    ]);
    expect(screen.queryByText(/\|---\|/)).toBeNull();
  });

  it('renders strikethrough and task lists', async () => {
    renderViewer();
    expect((await screen.findByText('ON_LOAN')).tagName).toBe('DEL');
    const boxes = screen.getAllByRole('checkbox') as HTMLInputElement[];
    expect(boxes.map((b) => b.checked)).toEqual([true, false]);
  });
});

describe('DocumentViewer code', () => {
  it('highlights a block with a language and copies it', async () => {
    const writeText = vi.fn();
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } });
    const { container } = renderViewer('```java\nint loans = 1;\nreturn loans;\n```');
    fireEvent.click(await screen.findByRole('button', { name: 'Copy code' }));
    expect(writeText).toHaveBeenCalledWith('int loans = 1;\nreturn loans;');
    // the theme's colours are inline styles: the keyword has one of its own
    const keyword = [...container.querySelectorAll<HTMLElement>('code span')].find((e) => e.textContent === 'int');
    expect(keyword?.style.color).toBeTruthy();
    vi.unstubAllGlobals();
  });

  it('leaves inline code and a block without a language plain', async () => {
    renderViewer('Run `renew` or\n\n```\nreturn loan\n```');
    expect((await screen.findByText('renew')).tagName).toBe('CODE');
    expect(screen.getByText('return loan').tagName).toBe('CODE');
    expect(screen.queryByRole('button', { name: 'Copy code' })).toBeNull();
  });

  it('draws a mermaid block', async () => {
    const { container } = renderViewer('```mermaid\nflowchart LR\n  A --> B\n```');
    await screen.findByRole('button', { name: 'Copy diagram source' });
    await waitFor(() => expect(container.querySelector('.markdown-content svg:not(.lucide)')).toBeTruthy());
    expect(screen.queryByText(/flowchart LR/)).toBeNull();
  });

  it('a diagram has one frame, other code keeps its own', async () => {
    const { container } = renderViewer('```mermaid\nflowchart LR\n```\n\n```java\nint a;\n```\n\n```\nplain\n```\n\n```mermaid\n```');
    const diagram = await screen.findByRole('button', { name: 'Copy diagram source' });
    expect(diagram.closest('pre')).toBeNull();
    // the Java block and the empty diagram, which is an empty block of code
    expect(screen.getAllByRole('button', { name: 'Copy code' }).map((b) => b.closest('pre') !== null)).toEqual([true, true]);
    expect(screen.getByText('plain').closest('pre')).toBeTruthy();
    expect(container.querySelectorAll('pre').length).toBe(3);
  });
});
