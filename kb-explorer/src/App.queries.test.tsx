import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen, waitFor } from '@testing-library/react';
import App from './App';

vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn(async () => ({ svg: '<svg></svg>' })) } }));

/** The app as it runs: its own query client and the real API client; only `fetch` is a stub. */
describe('repeating failed requests', () => {
  let requests: string[];
  /** The status of each answer to /documents/read, the last one repeated. */
  let readStatuses: number[];

  const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status });
  const reads = () => requests.filter((url) => url.includes('/documents/read')).length;

  beforeEach(() => {
    requests = [];
    window.HTMLElement.prototype.scrollIntoView = vi.fn();
    window.history.replaceState(null, '', '/?doc=sample/none.md');
    vi.stubGlobal('fetch', vi.fn(async (input: string) => {
      requests.push(input);
      if (input.includes('/documents/read')) {
        const status = readStatuses.length > 1 ? readStatuses.shift()! : readStatuses[0];
        return status === 200
          ? json({ path: 'sample/none.md', content: '# Found\n\nIt is back.', totalLength: 20, from: 0, to: 20 })
          : json({ title: 'Problem', status }, status);
      }
      if (input.includes('/documents/links')) return json({ outgoing: [], backlinks: [] });
      if (input.includes('/documents/relations')) return json({ names: [], outgoing: [], incoming: [] });
      return json([]);
    }));
  });

  afterEach(() => {
    cleanup();
    vi.unstubAllGlobals();
  });

  it('a missing document is asked for once and the error is shown', async () => {
    readStatuses = [404];
    render(<App />);
    expect(await screen.findByText('Failed to read document: sample/none.md', {}, { timeout: 900 })).toBeTruthy();
    // longer than the first retry delay (1 s)
    await new Promise((resolve) => setTimeout(resolve, 1500));
    expect(reads()).toBe(1);
  });

  it('a server error is retried', async () => {
    readStatuses = [500, 200];
    render(<App />);
    await waitFor(() => expect(reads()).toBe(2), { timeout: 3000 });
    expect(await screen.findByText('It is back.')).toBeTruthy();
  });
});
