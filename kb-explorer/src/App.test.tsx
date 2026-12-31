import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient } from '@tanstack/react-query';
import App from './App';
import { stubDialog } from './components/dialogStub';
import { kbApi } from './services/api';
import type { DocMeta, HybridSearchHit } from './types';

vi.mock('./services/api', () => ({
  kbApi: {
    listRepositories: vi.fn(),
    listDocuments: vi.fn(),
    readDocument: vi.fn(),
    searchKeyword: vi.fn(),
    searchSemantic: vi.fn(),
    searchHybrid: vi.fn(),
    getLinks: vi.fn(),
    getRelations: vi.fn(),
    listSections: vi.fn(),
  },
}));
vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn(async () => ({ svg: '<svg></svg>' })) } }));

const api = vi.mocked(kbApi);

const meta = (path: string, title: string): DocMeta => ({
  path,
  name: path.split('/').pop()!,
  size: 100,
  lastModifiedIso: '2026-11-01T00:00:00Z',
  status: 'stable',
  concept: true,
  okf: { type: 'Concept', title, status: 'stable', tags: [], trustTier: 'human-reviewed' } as DocMeta['okf'],
});

const DOCS = [
  meta('sample/domain/concepts/loan-lifecycle.md', 'Loan Lifecycle'),
  meta('sample/domain/model/checkout.md', 'Checkout'),
];
const hit = (path: string): HybridSearchHit => ({ path, keywordScore: 0.9, semanticScore: 0, hybridScore: 0.9, snippet: 'a snippet', matchType: 'keyword' });

function renderApp() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<App queryClient={client} />);
}

const searchInput = () => screen.getByRole('searchbox', { name: /search the knowledge base/i }) as HTMLInputElement;

async function search(query: string) {
  fireEvent.change(searchInput(), { target: { value: query } });
  await act(async () => {
    fireEvent.submit(searchInput().closest('form')!);
  });
}

beforeEach(() => {
  window.history.replaceState(null, '', '/');
  window.HTMLElement.prototype.scrollIntoView = vi.fn();
  api.listRepositories.mockResolvedValue([{ name: 'sample', available: true, documentCount: 2 }]);
  api.listDocuments.mockResolvedValue(DOCS);
  api.readDocument.mockImplementation(async (path: string) => ({ path, content: `# ${path}\n\nBody of ${path}.`, totalLength: 10, from: 0, to: 10 }));
  api.getLinks.mockResolvedValue({ outgoing: [], backlinks: [] });
  api.getRelations.mockResolvedValue({ names: [], outgoing: [], incoming: [] });
  api.listSections.mockResolvedValue([]);
  api.searchKeyword.mockResolvedValue(DOCS.map((d) => ({ path: d.path, score: 90, snippet: 'a snippet' })));
  api.searchSemantic.mockResolvedValue([hit(DOCS[1].path)]);
  api.searchHybrid.mockResolvedValue(DOCS.map((d) => hit(d.path)));
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('KB explorer', () => {
  it('renders the KB Explorer shell, dark only', async () => {
    renderApp();
    expect(screen.getByLabelText('KB Explorer logo')).toBeTruthy();
    expect(screen.getByRole('heading', { level: 1, name: 'KB Explorer' })).toBeTruthy();
    expect(screen.getByRole('contentinfo').textContent).toContain('KB Explorer · knowledge-server');
    expect(screen.queryByRole('button', { name: /toggle theme/i })).toBeNull();
    expect(document.documentElement.classList.contains('dark')).toBe(true);
    await screen.findByText('Loan Lifecycle');
  });

  it('the header shows the mark', async () => {
    renderApp();
    const header = within(screen.getByRole('banner'));
    const logos = header.getAllByRole('img', { name: 'KB Explorer logo' });
    expect(logos).toHaveLength(1);
    expect([...logos[0].querySelectorAll('path')].map((p) => p.getAttribute('stroke'))).toEqual(['currentColor', 'currentColor']);
    expect([...logos[0].querySelectorAll('rect')].map((r) => r.getAttribute('fill'))).toEqual(['var(--kb-brand)']);
    expect(logos[0].closest('a')?.getAttribute('aria-label')).toBe('KB Explorer home');
    await screen.findByText('Loan Lifecycle');
  });

  it('the results header counts sections and documents', async () => {
    api.searchHybrid.mockResolvedValue([hit(DOCS[0].path), hit(DOCS[1].path), hit(DOCS[0].path)]);
    renderApp();
    await search('loan');
    expect((await screen.findByText(/^3 sections in 2 documents for/)).textContent).toBe('3 sections in 2 documents for “loan”');
    api.searchHybrid.mockResolvedValue([hit(DOCS[0].path)]);
    await search('checkout');
    expect((await screen.findByText(/^1 section in 1 document for/)).textContent).toBe('1 section in 1 document for “checkout”');
  });

  it('search bar is one compact row without emoji', async () => {
    renderApp();
    const group = screen.getByRole('group', { name: 'Search mode' });
    const modes = within(group).getAllByRole('button');
    expect(modes.map((b) => b.textContent?.trim())).toEqual(['Keyword', 'Semantic', 'Hybrid']);
    expect(modes.map((b) => b.getAttribute('aria-pressed'))).toEqual(['false', 'false', 'true']); // hybrid by default
    const bar = searchInput().closest('form')!;
    expect(within(bar).getByLabelText('Filter by type')).toBeTruthy();
    expect(within(bar).getByLabelText('Filter by tag')).toBeTruthy();
    expect(bar.textContent).not.toMatch(/\p{Extended_Pictographic}/u);
    expect(screen.getByRole('banner').contains(bar)).toBe(true); // in the header, not a row of its own
  });

  it('switching mode re-runs the search', async () => {
    renderApp();
    await screen.findByText('Loan Lifecycle');
    fireEvent.change(screen.getByLabelText('Filter by tag'), { target: { value: 'fees' } });
    await search('lifecycle');
    expect(api.searchHybrid).toHaveBeenCalledWith('lifecycle', 20, { type: '', tag: 'fees', repository: '' });
    expect(api.searchKeyword).not.toHaveBeenCalled();
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Semantic' }));
    });
    expect(api.searchSemantic).toHaveBeenCalledWith('lifecycle', 20, { type: '', tag: 'fees', repository: '' });
    await waitFor(() => expect(screen.getAllByTestId('search-result')).toHaveLength(1));
    expect(screen.getByRole('button', { name: 'Semantic' }).getAttribute('aria-pressed')).toBe('true');
  });

  it('opening a result keeps the results', async () => {
    renderApp();
    await screen.findByText('Loan Lifecycle');
    await search('lifecycle');
    const results = await screen.findAllByTestId('search-result');
    expect(results).toHaveLength(2);
    await act(async () => {
      fireEvent.click(results[0]);
    });
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    const back = screen.getByRole('button', { name: /Back to results \(2\)/ });
    await act(async () => {
      fireEvent.click(back);
    });
    expect(screen.getAllByTestId('search-result')).toHaveLength(2);
    expect(api.searchHybrid).toHaveBeenCalledTimes(1); // no new request
    api.searchHybrid.mockResolvedValueOnce([hit(DOCS[1].path)]);
    await search('checkout');
    await waitFor(() => expect(screen.getAllByTestId('search-result')).toHaveLength(1));
  });

  it('shows each hit by rank, not as a misleading percentage', async () => {
    // The API's scores are rank-fusion values (about 1/61), not percentages
    api.searchHybrid.mockResolvedValueOnce(
      DOCS.map((d, i) => ({ ...hit(d.path), keywordScore: 1 / (61 + i), semanticScore: 1 / (61 + i), hybridScore: 2 / (61 + i), matchType: 'hybrid' as const })),
    );
    renderApp();
    await screen.findByText('Loan Lifecycle');
    await search('lifecycle');
    const results = await screen.findAllByTestId('search-result');
    expect(results.map((r) => within(r).getByTestId('result-rank').textContent)).toEqual(['#1', '#2']);
    expect(results[0].textContent).not.toMatch(/\d+%/);
    expect(results[0].textContent).toMatch(/Matched by keyword and meaning/);

    api.searchKeyword.mockResolvedValueOnce([{ path: DOCS[0].path, score: 1 / 61, snippet: '' }]);
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Keyword' }));
    });
    await waitFor(() => expect(screen.getAllByTestId('search-result')).toHaveLength(1));
    expect(screen.getByTestId('search-result').textContent).not.toMatch(/\d+%/);
  });

  it('slash focuses search, Esc clears it', async () => {
    renderApp();
    await screen.findByText('Loan Lifecycle');
    const notPrevented = fireEvent.keyDown(document.body, { key: '/' });
    expect(notPrevented).toBe(false); // default prevented: the "/" is not typed into the search box
    expect(document.activeElement).toBe(searchInput());

    const tag = screen.getByLabelText('Filter by tag') as HTMLInputElement;
    tag.focus();
    const typed = fireEvent.keyDown(tag, { key: '/' });
    expect(typed).toBe(true); // not prevented: the "/" reaches the field
    expect(document.activeElement).toBe(tag);

    await search('lifecycle');
    await screen.findAllByTestId('search-result');
    searchInput().focus();
    await act(async () => {
      fireEvent.keyDown(searchInput(), { key: 'Escape' });
    });
    expect(searchInput().value).toBe('');
    expect(screen.queryAllByTestId('search-result')).toHaveLength(0);
    expect(screen.queryByRole('region', { name: 'Search results' })).toBeNull();
    // the document view is back: with no document open, the home page
    expect(screen.getByRole('heading', { name: 'Welcome to KB Explorer' })).toBeTruthy();
  });

  it('searching shows progress in the results pane only', async () => {
    let answer!: (hits: HybridSearchHit[]) => void;
    api.searchHybrid.mockReturnValueOnce(new Promise((r) => (answer = r)));
    renderApp();
    await screen.findByText('Loan Lifecycle');
    await search('lifecycle');
    const pane = screen.getByRole('region', { name: 'Search results' });
    expect(within(pane).getByRole('status').textContent).toMatch(/Searching/);
    // the only progress indicator is inside the results pane: nothing covers the rest of the page
    expect(screen.getAllByRole('status')).toHaveLength(1);
    expect(document.querySelectorAll('[class*="absolute"][class*="inset-0"]')).toHaveLength(0);
    // and the rest stays usable: the tree still opens a document while the search is pending
    await act(async () => {
      fireEvent.click(within(tree()).getByText('Checkout'));
    });
    await screen.findByText(`Body of ${DOCS[1].path}.`);
    expect(searchInput().disabled).toBe(false);
    await act(async () => answer([]));
  });

  it('a failed search shows an inline error', async () => {
    api.searchHybrid.mockRejectedValueOnce(new Error('Search failed with HTTP 503'));
    renderApp();
    await screen.findByText('Loan Lifecycle');
    await search('lifecycle');
    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toMatch(/Search failed/);
    expect(alert.textContent).toMatch(/503/);
    expect(screen.queryByText(/No results/i)).toBeNull();
  });

  it('a failed document load shows an inline error', async () => {
    api.readDocument.mockRejectedValueOnce(new Error('HTTP 404'));
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent('sample/missing.md')}`);
    renderApp();
    const alert = await screen.findByRole('alert');
    expect(alert.textContent).toContain('sample/missing.md');
    expect(alert.textContent).toMatch(/404/);
  });

  it('the logo links home: it closes the document and resets the search', async () => {
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[1].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[1].path}.`);
    await search('lifecycle');
    await screen.findAllByTestId('search-result');
    const home = screen.getByRole('link', { name: 'KB Explorer home' });
    expect(screen.getByRole('banner').contains(home)).toBe(true);
    await act(async () => {
      fireEvent.click(home);
    });
    expect(screen.getByRole('heading', { name: 'Welcome to KB Explorer' })).toBeTruthy();
    expect(screen.queryByRole('region', { name: 'Search results' })).toBeNull();
    expect(searchInput().value).toBe('');
    expect(window.location.search).toBe('');
  });

  it('the home page shows the knowledge base at a glance and its features', async () => {
    renderApp();
    await waitFor(() => expect(screen.getByLabelText('Knowledge base at a glance').textContent).toContain('Documents2'));
    const features = screen.getByRole('region', { name: 'Features' });
    expect(within(features).getByRole('heading', { name: 'Search three ways' })).toBeTruthy();
    expect(within(features).getByRole('heading', { name: 'Browse by folder or type' })).toBeTruthy();
  });

  it('a deep link opens its document', async () => {
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[1].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[1].path}.`);
    expect(api.readDocument).toHaveBeenCalledWith(DOCS[1].path);
  });
});

/** The document a tree entry opens; the tree is the "Documents" landmark. */
const tree = () => screen.getByRole('complementary', { name: 'Documents' });
const pageAside = () => screen.getByRole('complementary', { name: 'On this page' });

describe('existing behaviour still works', () => {
  it('a deep link with an #anchor scrolls to that heading', async () => {
    const scrolled: string[] = [];
    window.HTMLElement.prototype.scrollIntoView = vi.fn(function (this: HTMLElement) {
      scrolled.push(this.id);
    });
    api.readDocument.mockResolvedValueOnce({ path: DOCS[0].path, content: '# Lifecycle\n\n## Loan States\n\nACTIVE, OVERDUE, RETURNED.', totalLength: 1, from: 0, to: 1 });
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}#loan-states`);
    renderApp();
    await screen.findByText('ACTIVE, OVERDUE, RETURNED.');
    await waitFor(() => expect(scrolled).toContain('loan-states'));
  });

  it('Back/Forward show the document the URL names', async () => {
    renderApp();
    const first = await within(tree()).findByText('Loan Lifecycle');
    await act(async () => {
      fireEvent.click(first);
    });
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    await act(async () => {
      fireEvent.click(within(tree()).getByText('Checkout'));
    });
    await screen.findByText(`Body of ${DOCS[1].path}.`);
    expect(new URLSearchParams(window.location.search).get('doc')).toBe(DOCS[1].path);

    await act(async () => {
      window.history.back();
    });
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    expect(screen.queryByText(`Body of ${DOCS[1].path}.`)).toBeNull();

    await act(async () => {
      window.history.forward();
    });
    await screen.findByText(`Body of ${DOCS[1].path}.`);
  });

  it('an open diagram keeps / from the search and closes on Back', async () => {
    stubDialog();
    api.readDocument.mockResolvedValueOnce({ path: DOCS[0].path, content: '```mermaid\nflowchart LR\n```', totalLength: 1, from: 0, to: 1 });
    renderApp();
    await act(async () => {
      fireEvent.click(await within(tree()).findByText('Loan Lifecycle'));
    });
    const expand = await screen.findByRole('button', { name: 'Expand diagram' });
    fireEvent.click(expand);
    expect(document.querySelector('dialog')?.open).toBe(true);
    fireEvent.keyDown(document.body, { key: '/' });
    expect(document.activeElement?.tagName).not.toBe('INPUT');

    await act(async () => {
      window.history.back();
    });
    await waitFor(() => expect(document.querySelector('dialog')).toBeNull());
    fireEvent.keyDown(document.body, { key: '/' });
    expect(document.activeElement?.tagName).toBe('INPUT'); // the shortcut works again
  });

  it('an expanded diagram does not open again in the document Back leads to', async () => {
    stubDialog();
    api.readDocument.mockImplementation(async (path: string) => ({ path, content: `\`\`\`mermaid\nflowchart ${path}\n\`\`\`\n\nBody of ${path}.`, totalLength: 1, from: 0, to: 1 }));
    renderApp();
    for (const [i, title] of ['Loan Lifecycle', 'Checkout'].entries()) {
      await act(async () => {
        fireEvent.click(await within(tree()).findByText(title));
      });
      await screen.findByText(`Body of ${DOCS[i].path}.`);
    }
    fireEvent.click(await screen.findByRole('button', { name: 'Expand diagram' }));
    for (const [go, doc] of [['back', DOCS[0]], ['forward', DOCS[1]]] as const) {
      await act(async () => {
        window.history[go]();
      });
      await screen.findByText(`Body of ${doc.path}.`);
      await screen.findByRole('button', { name: 'Expand diagram' });
      expect(document.querySelector('dialog')).toBeNull();
    }
  });

  it('Back after opening a search result still offers the kept results', async () => {
    renderApp();
    await screen.findByText('Loan Lifecycle');
    await search('lifecycle');
    await act(async () => {
      fireEvent.click((await screen.findAllByTestId('search-result'))[0]);
    });
    await act(async () => {
      fireEvent.click(within(tree()).getByText('Checkout'));
    });
    await act(async () => {
      window.history.back();
    });
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    expect(screen.getByRole('button', { name: /Back to results \(2\)/ })).toBeTruthy();
  });

  it('the table of contents lists the sections and the links panel opens a linked document', async () => {
    api.listSections.mockResolvedValue([
      { title: 'Loan States', level: 2, lineNumber: 3 },
      { title: 'Terminal States', level: 3, lineNumber: 9 },
    ]);
    api.getLinks.mockResolvedValue({ outgoing: [{ target: DOCS[1].path, exists: true }, { target: 'sample/gone.md', exists: false }], backlinks: [] });
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[0].path}.`);

    const toc = await within(pageAside()).findByRole('navigation');
    expect(within(toc).getAllByRole('link').map((a) => [a.textContent, a.getAttribute('href')])).toEqual([
      ['Loan States', '#loan-states'],
      ['Terminal States', '#terminal-states'],
    ]);
    expect(within(pageAside()).getByText('gone.md').className).toContain('line-through');

    await act(async () => {
      fireEvent.click(await within(pageAside()).findByRole('button', { name: 'Checkout' }));
    });
    await screen.findByText(`Body of ${DOCS[1].path}.`);
    expect(api.readDocument).toHaveBeenCalledWith(DOCS[1].path);
  });

  it('the relations panel opens a related document', async () => {
    api.getRelations.mockImplementation(async (path: string) =>
      path === DOCS[0].path
        ? { names: [], outgoing: [{ relation: 'depends on', target: DOCS[1].path, title: 'Checkout', targetText: 'checkout' }], incoming: [] }
        : { names: [], outgoing: [], incoming: [{ relation: 'depends on', source: DOCS[0].path, title: 'Loan Lifecycle' }] },
    );
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    await within(pageAside()).findByRole('heading', { name: 'Relations (1)' });

    await act(async () => {
      fireEvent.click(within(pageAside()).getByRole('button', { name: 'Checkout' }));
    });
    await screen.findByText(`Body of ${DOCS[1].path}.`);
    expect(new URLSearchParams(window.location.search).get('doc')).toBe(DOCS[1].path);
    // the opened document shows its own relations: the one pointing back
    await within(pageAside()).findByRole('heading', { name: 'Related from (1)' });
    expect(within(pageAside()).queryByRole('heading', { name: /^Relations/ })).toBeNull();
  });

  it('the header shows the other names of a document', async () => {
    api.getRelations.mockImplementation(async (path: string) => ({
      names: path === DOCS[0].path ? ['Fines', 'Late fees'] : [],
      outgoing: [],
      incoming: [],
    }));
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    const names = await screen.findByText('Also known as:');
    expect(names.parentElement!.textContent).toBe('Also known as: Fines, Late fees');
    // the header and the panel share one request for the document
    expect(api.getRelations).toHaveBeenCalledTimes(1);
    // names alone open no relations block
    expect(within(pageAside()).queryByRole('heading', { name: /Relations|Related from/ })).toBeNull();
  });

  it('one relations request per document, although the header mounts after the panel', async () => {
    // the relations answer first, the document body later: the header then finds the answer in place
    let releaseBody = () => {};
    const body = new Promise<void>((resolve) => {
      releaseBody = resolve;
    });
    api.readDocument.mockImplementation(async (path: string) => {
      await body;
      return { path, content: `# ${path}\n\nBody of ${path}.`, totalLength: 10, from: 0, to: 10 };
    });
    api.getRelations.mockResolvedValue({
      names: ['Fines'],
      outgoing: [{ relation: 'depends on', target: DOCS[1].path, title: 'Checkout', targetText: 'checkout' }],
      incoming: [],
    });
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    renderApp();
    await within(pageAside()).findByRole('heading', { name: 'Relations (1)' });
    expect(screen.queryByText(`Body of ${DOCS[0].path}.`)).toBeNull();
    releaseBody();
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    await screen.findByText('Also known as:');
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(api.getRelations).toHaveBeenCalledTimes(1);
  });

  it('a document without an OKF type still shows its other names', async () => {
    const plain: DocMeta = { ...DOCS[0], okf: { title: 'Loan Lifecycle', tags: [] } as unknown as DocMeta['okf'] };
    api.listDocuments.mockResolvedValue([plain, DOCS[1]]);
    api.getRelations.mockResolvedValue({ names: ['Fines'], outgoing: [], incoming: [] });
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(plain.path)}`);
    renderApp();
    await screen.findByText(`Body of ${plain.path}.`);
    const names = await screen.findByText('Also known as:');
    expect(names.parentElement!.textContent).toBe('Also known as: Fines');
    // no OKF block: no type pill
    expect(screen.queryByText('Knowledge repository')).toBeNull();
    expect(names.parentElement!.parentElement!.children).toHaveLength(1);
  });

  it('a document without names and relations looks as before', async () => {
    api.getLinks.mockResolvedValue({ outgoing: [{ target: DOCS[1].path, exists: true }], backlinks: [] });
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    await within(pageAside()).findByRole('heading', { name: 'Links (1)' });
    await waitFor(() => expect(api.getRelations).toHaveBeenCalledWith(DOCS[0].path));
    expect(screen.queryByText('Also known as:')).toBeNull();
    expect(within(pageAside()).getAllByRole('heading').map((h) => h.textContent!.trim())).toEqual(['Links (1)']);
  });

  it('a failed relations request leaves the document, contents and links in place', async () => {
    api.getRelations.mockRejectedValue(new Error('Failed to load relations'));
    api.listSections.mockResolvedValue([{ title: 'Loan States', level: 2, lineNumber: 3 }]);
    api.getLinks.mockResolvedValue({ outgoing: [{ target: DOCS[1].path, exists: true }], backlinks: [] });
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    renderApp();
    await screen.findByText(`Body of ${DOCS[0].path}.`);
    const toc = await within(pageAside()).findByRole('navigation');
    expect(within(toc).getAllByRole('link').map((a) => a.textContent)).toEqual(['Loan States']);
    await within(pageAside()).findByRole('button', { name: 'Checkout' });
    await waitFor(() => expect(api.getRelations).toHaveBeenCalled());
    expect(within(pageAside()).queryByRole('heading', { name: /Relations|Related from/ })).toBeNull();
    expect(screen.queryByText('Also known as:')).toBeNull();
    expect(screen.queryByText(/Failed to load relations/)).toBeNull();
  });

  it('the tree shows Folders by default and switches to Types', async () => {
    renderApp();
    await within(tree()).findByText('Loan Lifecycle');
    const view = within(tree()).getByRole('group', { name: 'Tree view' });
    expect(within(view).getAllByRole('button').map((b) => b.textContent?.trim())).toEqual(['Folders', 'Types']);
    expect(within(view).getByRole('button', { name: /Folders/ }).getAttribute('aria-pressed')).toBe('true');
    expect(within(tree()).getByText('concepts')).toBeTruthy(); // folders are shown
    await act(async () => {
      fireEvent.click(within(view).getByRole('button', { name: /Types/ }));
    });
    expect(within(view).getByRole('button', { name: /Types/ }).getAttribute('aria-pressed')).toBe('true');
    expect(within(tree()).queryByText('concepts')).toBeNull();
    expect(within(tree()).getByText('Loan Lifecycle')).toBeTruthy();
  });

  it('tree rows mark status and trust with compact labelled glyphs, not text pills', async () => {
    api.listDocuments.mockResolvedValue([
      DOCS[0], // stable, human-reviewed
      { ...DOCS[1], status: 'draft', okf: { ...DOCS[1].okf!, status: 'draft', trustTier: 'unverified' } },
    ]);
    renderApp();
    const lifecycle = (await within(tree()).findByText('Loan Lifecycle')).closest('button')!;
    const checkout = within(tree()).getByText('Checkout').closest('button')!;

    // the glyphs carry the meaning for assistive tech and as a tooltip
    expect(within(lifecycle).getByRole('img', { name: 'Status: stable' }).getAttribute('title')).toBe('Status: stable');
    expect(within(lifecycle).getByRole('img', { name: 'Trust: human-reviewed' })).toBeTruthy();
    expect(within(checkout).getByRole('img', { name: 'Status: draft' })).toBeTruthy();
    // unverified is the default and gets no mark
    expect(within(checkout).queryByRole('img', { name: /Trust/ })).toBeNull();
    // no words beside the title
    expect(within(lifecycle).queryByText('stable')).toBeNull();
    expect(within(checkout).queryByText('draft')).toBeNull();
    expect(within(lifecycle).queryByText('Human-reviewed')).toBeNull();
  });

  it('a status filter narrows the tree', async () => {
    api.listDocuments.mockResolvedValue([DOCS[0], { ...DOCS[1], status: 'draft', okf: { ...DOCS[1].okf!, status: 'draft' } }]);
    renderApp();
    await within(tree()).findByText('Checkout');
    const draft = within(tree()).getByRole('button', { name: 'draft' });
    await act(async () => {
      fireEvent.click(draft);
    });
    expect(draft.getAttribute('aria-pressed')).toBe('true');
    expect(within(tree()).getByText('Checkout')).toBeTruthy();
    expect(within(tree()).queryByText('Loan Lifecycle')).toBeNull();
  });
});

describe('KB explorer with several knowledge repositories', () => {
  beforeEach(() => {
    api.listRepositories.mockResolvedValue([
      { name: 'sample', available: true, documentCount: 2 },
      { name: 'handbook', available: true, documentCount: 1 },
      { name: 'ghost', available: false, documentCount: 0 },
    ]);
    api.listDocuments.mockResolvedValue([...DOCS, { ...meta('handbook/guides/setup.md', 'Setup'), repository: 'handbook' }]);
  });

  it('shows a section per repository in the folder view, unavailable ones disabled', async () => {
    renderApp();
    await screen.findByText('Loan Lifecycle');
    const aside = screen.getByRole('complementary', { name: 'Documents' });
    expect(within(aside).getByRole('button', { name: /sample/ })).toBeTruthy();
    expect(within(aside).getByRole('button', { name: /handbook/ })).toBeTruthy();
    expect(within(aside).getByText('Setup')).toBeTruthy();
    expect(within(aside).getByText('ghost').closest('[aria-disabled="true"]')).toBeTruthy();
    expect(within(aside).getByText('unavailable')).toBeTruthy();
  });

  it('searches one repository when it is chosen in the repository filter', async () => {
    renderApp();
    await screen.findByText('Loan Lifecycle');
    const select = await screen.findByLabelText('Filter by repository');
    expect(within(select).queryByRole('option', { name: 'ghost' })).toBeNull();
    fireEvent.change(select, { target: { value: 'handbook' } });
    await search('setup');
    expect(api.searchHybrid).toHaveBeenCalledWith('setup', 20, { type: '', tag: '', repository: 'handbook' });
  });
});
