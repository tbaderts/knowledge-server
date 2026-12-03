import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import RelationsPanel from './RelationsPanel';
import { kbApi } from '../services/api';
import type { DocRelations } from '../types';

vi.mock('../services/api', () => ({ kbApi: { getRelations: vi.fn() } }));

const PATH = 'sample/concepts/late-fees.md';

function renderPanel(relations: DocRelations, onSelectDoc = vi.fn()) {
  vi.mocked(kbApi.getRelations).mockResolvedValue(relations);
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  const view = render(
    <QueryClientProvider client={client}>
      <RelationsPanel documentPath={PATH} onSelectDoc={onSelectDoc} />
    </QueryClientProvider>,
  );
  return { ...view, onSelectDoc };
}

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('RelationsPanel', () => {
  it('groups outgoing relations by name', async () => {
    const { onSelectDoc } = renderPanel({
      names: [],
      outgoing: [
        { relation: 'depends on', target: 'sample/concepts/loans.md', title: 'Loan lifecycle', targetText: 'loans' },
        { relation: 'constrains', target: 'sample/guides/renewals.md', title: 'Renewals', targetText: 'renewals' },
        { relation: 'depends on', target: 'sample/concepts/catalogue.md', title: null, targetText: 'catalogue' },
      ],
      incoming: [],
    });

    const block = (await screen.findByRole('heading', { name: 'Relations (3)' })).parentElement!;
    expect(kbApi.getRelations).toHaveBeenCalledWith(PATH);
    // each relation name once, with its targets under it: by title, or by file name without one
    const groups = within(block).getAllByRole('group');
    // each group is named by its visible relation name
    expect(groups.map((g) => document.getElementById(g.getAttribute('aria-labelledby')!)!.textContent)).toEqual([
      'depends on',
      'constrains',
    ]);
    expect(within(block).getByRole('group', { name: 'constrains' })).toBe(groups[1]);
    expect(within(groups[0]).getAllByRole('button').map((b) => b.textContent)).toEqual(['Loan lifecycle', 'catalogue.md']);
    expect(within(groups[1]).getAllByRole('button').map((b) => b.textContent)).toEqual(['Renewals']);
    expect(within(block).getAllByText('depends on')).toHaveLength(1);
    expect(screen.queryByRole('heading', { name: /Related from/ })).toBeNull();

    fireEvent.click(within(groups[1]).getByRole('button', { name: 'Renewals' }));
    expect(onSelectDoc).toHaveBeenCalledWith('sample/guides/renewals.md');
  });

  it('shows unresolved targets as text and lists incoming relations', async () => {
    const { onSelectDoc } = renderPanel({
      names: [],
      outgoing: [{ relation: 'uses', target: null, title: null, targetText: 'no-such-thing' }],
      incoming: [{ relation: 'constrains', source: 'sample/guides/renewals.md', title: 'Renewals' }],
    });

    const unresolved = await screen.findByText('no-such-thing');
    expect(unresolved.tagName).toBe('SPAN');
    expect(unresolved.className).toContain('line-through');
    expect(screen.queryByRole('button', { name: 'no-such-thing' })).toBeNull();

    const from = screen.getByRole('heading', { name: 'Related from (1)' }).parentElement!;
    const row = within(from).getByRole('listitem');
    expect(row.textContent).toBe('Renewalsconstrains');
    fireEvent.click(within(row).getByRole('button', { name: 'Renewals' }));
    expect(onSelectDoc).toHaveBeenCalledWith('sample/guides/renewals.md');
  });

  it('renders nothing without relations', async () => {
    const { container } = renderPanel({ names: ['Fines'], outgoing: [], incoming: [] });
    await waitFor(() => expect(kbApi.getRelations).toHaveBeenCalled());
    await waitFor(() => expect(container.innerHTML).toBe(''));
  });

  it('renders nothing when the request fails', async () => {
    vi.mocked(kbApi.getRelations).mockRejectedValue(new Error('404'));
    const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
    const { container } = render(
      <QueryClientProvider client={client}>
        <RelationsPanel documentPath={PATH} onSelectDoc={vi.fn()} />
      </QueryClientProvider>,
    );
    await waitFor(() => expect(kbApi.getRelations).toHaveBeenCalled());
    expect(container.innerHTML).toBe('');
  });
});
