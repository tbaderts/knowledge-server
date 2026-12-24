import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import LinksPanel from './LinksPanel';
import { kbApi } from '../services/api';

vi.mock('../services/api', () => ({ kbApi: { getLinks: vi.fn(), listDocuments: vi.fn() } }));

function renderPanel(outgoing: { target: string; exists: boolean }[]) {
  vi.mocked(kbApi.getLinks).mockResolvedValue({ outgoing, backlinks: [] });
  vi.mocked(kbApi.listDocuments).mockResolvedValue([]);
  const onSelectDoc = vi.fn();
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  render(
    <QueryClientProvider client={client}>
      <LinksPanel documentPath="sample/concepts/loans.md" onSelectDoc={onSelectDoc} />
    </QueryClientProvider>,
  );
  return onSelectDoc;
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('LinksPanel', () => {
  // the server reports such a file as existing but returns documents only
  it('shows a link to a file that is not a document as plain text', async () => {
    const onSelectDoc = renderPanel([
      { target: 'sample/concepts/data.json', exists: true },
      { target: 'sample/concepts/late-fees.md', exists: true },
    ]);

    const file = await screen.findByText('data.json');
    expect(file.tagName).toBe('SPAN');
    expect(file.className).not.toContain('line-through');
    expect(file.title).toBe('sample/concepts/data.json');

    expect(screen.getAllByRole('button').map((b) => b.textContent)).toEqual(['late-fees.md']);
    fireEvent.click(screen.getByRole('button', { name: 'late-fees.md' }));
    expect(onSelectDoc).toHaveBeenCalledWith('sample/concepts/late-fees.md');
  });

  it('marks a missing target of any kind', async () => {
    renderPanel([
      { target: 'sample/concepts/gone.md', exists: false },
      { target: 'sample/concepts/gone.json', exists: false },
    ]);

    for (const name of ['gone.md', 'gone.json']) {
      expect((await screen.findByText(name)).className).toContain('line-through');
    }
    expect(screen.queryByRole('button')).toBeNull();
  });
});
