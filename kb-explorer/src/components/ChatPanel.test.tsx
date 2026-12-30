import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient } from '@tanstack/react-query';
import mermaid from 'mermaid';
import App from '../App';
import { kbApi } from '../services/api';
import { stubDialog } from './dialogStub';
import type { ChatMessage, ChatStreamEvent, DocMeta } from '../types';

vi.mock('../services/api', () => ({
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
    chatStatus: vi.fn(),
    chat: vi.fn(),
  },
}));
vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn(async () => ({ svg: '<svg data-testid="diagram"></svg>' })) } }));

const api = vi.mocked(kbApi);

const meta = (path: string, title: string): DocMeta => ({
  path,
  name: path.split('/').pop()!,
  size: 100,
  lastModifiedIso: '2026-11-01T00:00:00Z',
  status: 'stable',
  concept: true,
  okf: { type: 'Concept', title, status: 'stable', tags: [], trustTier: 'unverified' } as DocMeta['okf'],
});
const DOCS = [meta('sample/concepts/loan-lifecycle.md', 'Loan Lifecycle'), meta('sample/guides/renewals.md', 'Renewals')];

/** A chat call the test drives: send events, then end (or fail) the stream. */
interface PendingChat {
  messages: ChatMessage[];
  signal: AbortSignal;
  send: (...events: ChatStreamEvent[]) => Promise<void>;
  end: () => Promise<void>;
  fail: (message: string) => Promise<void>;
}

function driveChat(): PendingChat[] {
  const calls: PendingChat[] = [];
  api.chat.mockImplementation((messages, signal, onEvent) =>
    new Promise<void>((resolve, reject) => {
      signal.addEventListener('abort', () => reject(new DOMException('aborted', 'AbortError')));
      calls.push({
        messages,
        signal,
        send: async (...events) => act(async () => events.forEach(onEvent)),
        end: async () => act(async () => resolve()),
        fail: async (message) => act(async () => reject(new Error(message))),
      });
    }),
  );
  return calls;
}

function renderApp() {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(<App queryClient={client} />);
}

// getByRole leaves out hidden elements, so these find a pane only while it is the one shown
const panel = () => within(screen.getByRole('main')).getByRole('region', { name: 'Chat' });
const chatShown = () => screen.queryByRole('region', { name: 'Chat' }) !== null;
const outline = () => screen.queryByRole('complementary', { name: 'On this page' });
const question = () => within(panel()).getByRole('textbox', { name: 'Question for the knowledge base' }) as HTMLInputElement;

const tree = () => screen.getByRole('complementary', { name: 'Documents' });

async function click(element: HTMLElement) {
  await act(async () => {
    fireEvent.click(element);
  });
}
const show = (view: 'Document' | 'Chat') => click(screen.getByRole('button', { name: view }));
const pressed = (view: 'Document' | 'Chat') => screen.getByRole('button', { name: view }).getAttribute('aria-pressed');
const openDocument = (path: string) => window.history.replaceState(null, '', `/?doc=${encodeURIComponent(path)}`);
const heading = (path: string) => screen.queryByRole('heading', { name: path });

async function search(text: string) {
  const input = screen.getByRole('searchbox', { name: 'Search the knowledge base' });
  fireEvent.change(input, { target: { value: text } });
  await act(async () => {
    fireEvent.submit(input.closest('form')!);
  });
}

async function openChat() {
  renderApp();
  await within(tree()).findByText('Loan Lifecycle');
  await act(async () => {
    fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
  });
  await waitFor(() => expect(question().disabled).toBe(false));
}

async function ask(text: string) {
  fireEvent.change(question(), { target: { value: text } });
  await act(async () => {
    fireEvent.submit(question().closest('form')!);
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
  api.chatStatus.mockResolvedValue({ available: true, provider: 'ollama', model: 'qwen3', reason: null });
  api.searchHybrid.mockResolvedValue([
    { path: DOCS[1].path, keywordScore: 0.9, semanticScore: 0, hybridScore: 0.9, snippet: 'a snippet', matchType: 'keyword' },
  ]);
  api.searchKeyword.mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

describe('chat panel', () => {
  it('asks, streams Markdown and opens a source', async () => {
    const calls = driveChat();
    await openChat();
    const toggle = screen.getByRole('button', { name: 'Chat' });
    expect(toggle.getAttribute('aria-pressed')).toBe('true');

    await ask('How do renewals work?');
    expect(calls[0].messages).toEqual([{ role: 'user', content: 'How do renewals work?' }]);
    expect(within(panel()).getByTestId('chat-question').textContent).toBe('How do renewals work?');

    await calls[0].send({ type: 'tool', name: 'searchKnowledgeBase' });
    expect(within(panel()).getByText('Searching the knowledge base…')).toBeTruthy();
    await calls[0].send({ type: 'text', text: 'A renewal moves the loan to ' }, { type: 'text', text: '**PendingRenewal**.' });
    const answer = within(panel()).getByTestId('chat-answer');
    expect(answer.querySelector('strong')?.textContent).toBe('PendingRenewal'); // rendered Markdown, as it streams
    expect(question().disabled).toBe(true); // one question at a time

    await calls[0].send({ type: 'done', sources: ['sample/guides/renewals.md'], incomplete: false });
    await calls[0].end();
    expect(question().disabled).toBe(false);
    expect(within(panel()).queryByText('Searching the knowledge base…')).toBeNull();
    const source = within(answer).getByRole('button', { name: 'Open source sample/guides/renewals.md' });
    await act(async () => {
      fireEvent.click(source);
    });
    await screen.findByText('Body of sample/guides/renewals.md.');
    expect(new URLSearchParams(window.location.search).get('doc')).toBe('sample/guides/renewals.md');
    expect(chatShown()).toBe(false); // the document takes the pane
  });

  it('sends earlier exchanges with the next question', async () => {
    const calls = driveChat();
    await openChat();
    await ask('first');
    await calls[0].send({ type: 'text', text: 'one' }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    await ask('second');
    expect(calls[1].messages).toEqual([
      { role: 'user', content: 'first' },
      { role: 'assistant', content: 'one' },
      { role: 'user', content: 'second' },
    ]);
  });

  it('Stop aborts and keeps the partial answer', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: 'partial answer' });
    await act(async () => {
      fireEvent.click(within(panel()).getByRole('button', { name: 'Stop' }));
    });
    expect(calls[0].signal.aborted).toBe(true);
    expect(question().disabled).toBe(false);
    expect(within(panel()).getByTestId('chat-answer').textContent).toContain('partial answer');
    expect(within(panel()).getByText('Stopped.')).toBeTruthy();
    expect(within(panel()).queryByRole('alert')).toBeNull(); // an abort is not an error
  });

  it('Clear empties the conversation', async () => {
    const calls = driveChat();
    await openChat();
    await ask('first');
    await calls[0].send({ type: 'text', text: 'one' }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    await act(async () => {
      fireEvent.click(within(panel()).getByRole('button', { name: 'Clear the conversation' }));
    });
    expect(within(panel()).queryAllByTestId('chat-question')).toHaveLength(0);
    await ask('again');
    expect(calls[1].messages).toEqual([{ role: 'user', content: 'again' }]);
  });

  it('Summarise sends a question naming the open document', async () => {
    const calls = driveChat();
    await openChat();
    expect(within(panel()).queryByRole('button', { name: /Summarise this document/ })).toBeNull(); // no document
    await click(within(tree()).getByText('Renewals'));
    await show('Chat');
    expect(within(panel()).getByText(DOCS[1].path)).toBeTruthy(); // names the open document
    await click(within(panel()).getByRole('button', { name: /Summarise this document/ }));
    const sent = calls[0].messages.at(-1)!.content;
    expect(sent).toContain('`sample/guides/renewals.md`');
    expect(within(panel()).getByTestId('chat-question').textContent).toBe(sent);
  });

  it('disables input and shows the reason when chat is unavailable', async () => {
    api.chatStatus.mockResolvedValue({ available: false, provider: 'ollama', model: null, reason: 'Chat is not enabled: set knowledge.chat.enabled=true and a chat model.' });
    renderApp();
    await screen.findByText('Loan Lifecycle');
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
    });
    expect(await within(panel()).findByText(/Chat is not enabled/)).toBeTruthy();
    expect(question().disabled).toBe(true);
    expect((within(panel()).getByRole('button', { name: 'Send question' }) as HTMLButtonElement).disabled).toBe(true);
  });

  it('names the model and provider', async () => {
    api.chatStatus.mockResolvedValue({ available: true, provider: 'ollama', model: 'qwen3:4b', reason: null });
    renderApp();
    await within(tree()).findByText('Loan Lifecycle');
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
    });
    expect(await within(panel()).findByText('qwen3:4b · Ollama')).toBeTruthy();
  });

  it('names a hosted provider', async () => {
    api.chatStatus.mockResolvedValue({ available: true, provider: 'anthropic', model: 'claude-haiku-5-5', reason: null });
    renderApp();
    await within(tree()).findByText('Loan Lifecycle');
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
    });
    expect(await within(panel()).findByText('claude-haiku-5-5 · Anthropic')).toBeTruthy();
  });

  it('says why when the chat status cannot be read', async () => {
    api.chatStatus.mockRejectedValue(new Error('Chat status failed with HTTP 404'));
    renderApp();
    await within(tree()).findByText('Loan Lifecycle');
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
    });
    expect(await within(panel()).findByText(/Chat is unavailable: Chat status failed with HTTP 404/)).toBeTruthy();
    expect(question().disabled).toBe(true);
  });

  it('shows the incomplete note', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: 'Part of it.' }, { type: 'done', sources: [], incomplete: true });
    await calls[0].end();
    expect(within(panel()).getByText(/stopped at the step limit and may be incomplete/)).toBeTruthy();
  });

  it('shows a stream error inline and the app stays usable', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'error', message: 'The chat model is unreachable: Connection refused' });
    await calls[0].end();
    const alert = within(panel()).getByRole('alert');
    expect(alert.textContent).toContain('The chat model is unreachable');
    expect(question().disabled).toBe(false);

    // a failed request (HTTP error) is shown the same way
    await ask('again');
    await calls[1].fail('Chat is not enabled (HTTP 503)');
    expect(within(panel()).getAllByRole('alert').at(-1)!.textContent).toContain('HTTP 503');

    // the tree still opens a document
    await act(async () => {
      fireEvent.click(within(tree()).getByText('Renewals'));
    });
    await screen.findByText('Body of sample/guides/renewals.md.');
  });

  it('Chat takes the centre pane', async () => {
    openDocument(DOCS[0].path);
    await openChat();
    expect(panel()).toBeTruthy();
    expect(screen.queryByRole('complementary', { name: 'Chat' })).toBeNull();
    expect(heading(DOCS[0].path)).toBeNull();
    expect(outline()).toBeNull();
    expect(tree()).toBeTruthy();
    expect([pressed('Document'), pressed('Chat')]).toEqual(['false', 'true']);
  });

  it('Document returns to what was shown', async () => {
    // an open document
    openDocument(DOCS[0].path);
    await openChat();
    await show('Document');
    expect(chatShown()).toBe(false);
    expect(heading(DOCS[0].path)).toBeTruthy();
    expect(outline()).toBeTruthy();
    expect([pressed('Document'), pressed('Chat')]).toEqual(['true', 'false']);

    // search results
    await search('renewals');
    expect(screen.getByRole('region', { name: 'Search results' })).toBeTruthy();
    await show('Chat');
    expect(screen.queryByRole('region', { name: 'Search results' })).toBeNull();
    await show('Document');
    expect(screen.getByRole('region', { name: 'Search results' })).toBeTruthy();

    // the home page
    await click(screen.getByRole('link', { name: 'KB Explorer home' }));
    const home = within(screen.getByRole('main')).getAllByRole('heading')[0].textContent;
    await show('Chat');
    expect(within(screen.getByRole('main')).getAllByRole('heading')[0].textContent).not.toBe(home);
    await show('Document');
    expect(within(screen.getByRole('main')).getAllByRole('heading')[0].textContent).toBe(home);
  });

  it('a source opens in the document view, also when its document is the open one', async () => {
    const calls = driveChat();
    openDocument(DOCS[0].path);
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: 'See the sources.' }, { type: 'done', sources: [DOCS[0].path, DOCS[1].path], incomplete: false });
    await calls[0].end();
    for (const path of [DOCS[0].path, DOCS[1].path]) {
      await show('Chat');
      await click(within(panel()).getByRole('button', { name: `Open source ${path}` }));
      expect(chatShown()).toBe(false);
      expect(await screen.findByRole('heading', { name: path })).toBeTruthy();
      expect(new URLSearchParams(window.location.search).get('doc')).toBe(path);
    }
  });

  it('opening anything else leaves the chat', async () => {
    await openChat();
    // the tree
    await click(within(tree()).getByText('Renewals'));
    expect(chatShown()).toBe(false);
    expect(await screen.findByRole('heading', { name: DOCS[1].path })).toBeTruthy();
    // a search
    await show('Chat');
    await search('renewals');
    expect(chatShown()).toBe(false);
    expect(screen.getByRole('region', { name: 'Search results' })).toBeTruthy();
    // another mode runs the active search again
    await show('Chat');
    await click(screen.getByRole('button', { name: 'Keyword' }));
    expect(screen.getByRole('region', { name: 'Search results' })).toBeTruthy();
    // Esc only resets the search
    await show('Chat');
    fireEvent.keyDown(screen.getByRole('searchbox', { name: 'Search the knowledge base' }), { key: 'Escape' });
    expect(chatShown()).toBe(true);
    // so do an empty search and a mode change without a search
    await search('  ');
    await click(screen.getByRole('button', { name: 'Hybrid' }));
    expect(chatShown()).toBe(true);
    // browser Back/Forward
    openDocument(DOCS[0].path);
    await act(async () => {
      window.dispatchEvent(new PopStateEvent('popstate'));
    });
    expect(chatShown()).toBe(false);
    expect(await screen.findByRole('heading', { name: DOCS[0].path })).toBeTruthy();
    // the home link
    await show('Chat');
    await click(screen.getByRole('link', { name: 'KB Explorer home' }));
    expect(chatShown()).toBe(false);
    expect(heading(DOCS[0].path)).toBeNull();
  });

  it('switching keeps the conversation, question and scroll position', async () => {
    const calls = driveChat();
    openDocument(DOCS[0].path);
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: 'kept' }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    fireEvent.change(question(), { target: { value: 'not sent yet' } });
    within(panel()).getByRole('log').scrollTop = 120;
    await show('Document');
    await show('Chat');
    expect(within(panel()).getByTestId('chat-question').textContent).toBe('q');
    expect(within(panel()).getByTestId('chat-answer').textContent).toContain('kept');
    expect(question().value).toBe('not sent yet');
    expect(within(panel()).getByRole('log').scrollTop).toBe(120);
  });

  it('an answer keeps streaming while the document is shown', async () => {
    const calls = driveChat();
    openDocument(DOCS[0].path);
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: 'before, ' });
    await show('Document');
    await calls[0].send({ type: 'text', text: 'meanwhile' });
    expect(calls[0].signal.aborted).toBe(false);
    await show('Chat');
    expect(within(panel()).getByTestId('chat-answer').textContent).toContain('before, meanwhile');
  });

  it('an answer that arrived while the document was shown is scrolled to its end', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    const log = within(panel()).getByRole('log');
    const scrollTo = vi.fn();
    log.scrollTo = scrollTo;
    await show('Document');
    await calls[0].send({ type: 'text', text: 'all of it' }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    expect(scrollTo).not.toHaveBeenCalled(); // a hidden pane cannot scroll
    await show('Chat');
    expect(scrollTo).toHaveBeenCalledTimes(1);
    await show('Document');
    await show('Chat');
    expect(scrollTo).toHaveBeenCalledTimes(1); // nothing new: the position stays
  });

  it('a document that loads while the chat is shown scrolls to its anchor when it is shown', async () => {
    let release = () => {};
    const body = new Promise<void>((resolve) => {
      release = resolve;
    });
    api.readDocument.mockImplementation(async (p: string) => {
      await body;
      return { path: p, content: `# ${p}\n\n## How it works\n\nBody.`, totalLength: 10, from: 0, to: 10 };
    });
    const scroll = vi.mocked(window.HTMLElement.prototype.scrollIntoView);
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[1].path)}#how-it-works`);
    await openChat();
    await act(async () => release());
    await new Promise((resolve) => setTimeout(resolve, 80));
    expect(scroll).not.toHaveBeenCalled();
    await show('Document');
    await waitFor(() => expect(scroll).toHaveBeenCalledTimes(1));
    expect((scroll.mock.contexts[0] as HTMLElement).id).toBe('how-it-works');
  });

  it('the chat status is read only when the chat is shown', async () => {
    renderApp();
    await within(tree()).findByText('Loan Lifecycle');
    expect(api.chatStatus).not.toHaveBeenCalled();
    await show('Chat');
    await waitFor(() => expect(api.chatStatus).toHaveBeenCalledTimes(1));
    await show('Document');
    await show('Chat');
    await waitFor(() => expect(api.chatStatus).toHaveBeenCalledTimes(2)); // it may have changed since
  });

  /** Asks a question whose answer is `text`, and returns the answer. */
  async function answer(text: string) {
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    return within(panel()).getByTestId('chat-answer');
  }

  it('a citation opens its document at the anchor', async () => {
    const path = DOCS[1].path;
    api.readDocument.mockImplementation(async (p: string) => ({ path: p, content: `# ${p}\n\n## How it works\n\nBody.`, totalLength: 10, from: 0, to: 10 }));
    const scroll = vi.mocked(window.HTMLElement.prototype.scrollIntoView);
    await answer(`Plain ${path}, code \`${path}\`, link [Renewals](${path}) and section ${path}#how-it-works.`);
    const links = () => within(panel()).getAllByRole('link');
    expect(links().map((l) => l.textContent)).toEqual([path, path, 'Renewals', `${path}#how-it-works`]);
    for (const i of [0, 1, 2]) {
      await show('Chat');
      await click(links()[i]);
      expect(chatShown()).toBe(false);
      expect(await screen.findByRole('heading', { name: path })).toBeTruthy();
      expect(new URLSearchParams(window.location.search).get('doc')).toBe(path);
    }
    // at the section, also when the same citation is opened again
    for (const times of [1, 2]) {
      await show('Chat');
      await click(links()[3]);
      expect(window.location.hash).toBe('#how-it-works');
      await waitFor(() => expect(scroll).toHaveBeenCalledTimes(times));
      expect((scroll.mock.contexts.at(-1) as HTMLElement).id).toBe('how-it-works');
    }
    // switching the view does not move the document
    await show('Chat');
    await show('Document');
    await new Promise((resolve) => setTimeout(resolve, 80));
    expect(scroll).toHaveBeenCalledTimes(2);
  });

  it("a citation with the server's anchor scrolls to its heading", async () => {
    const path = DOCS[1].path;
    api.readDocument.mockImplementation(async (p: string) => ({ path: p, content: `# ${p}\n\n## The loan_copy table\n\n## Example\n\nOne.\n\n## Example\n\nTwo.`, totalLength: 10, from: 0, to: 10 }));
    const scroll = vi.mocked(window.HTMLElement.prototype.scrollIntoView);
    await answer(`${path}#the-loancopy-table and ${path}#example-1`);
    for (const [i, title] of ['The loan_copy table', 'Example'].entries()) {
      await show('Chat');
      await click(within(panel()).getAllByRole('link')[i]);
      await waitFor(() => expect(scroll).toHaveBeenCalledTimes(i + 1));
      const target = scroll.mock.contexts.at(-1) as HTMLElement;
      expect(target.textContent).toBe(title);
      if (title === 'Example') expect(target.nextElementSibling?.textContent).toBe('Two.');
    }
  });

  it('a click with a modifier key is left to the browser', async () => {
    const link = within(await answer(`See ${DOCS[1].path}.`)).getByRole('link');
    expect(link.getAttribute('href')).toBe(`?doc=${encodeURIComponent(DOCS[1].path)}`);
    link.addEventListener('click', (e) => e.preventDefault()); // jsdom cannot navigate
    fireEvent.click(link, { ctrlKey: true });
    expect(chatShown()).toBe(true);
  });

  it('unknown paths are not links', async () => {
    const shown = await answer('See sample/guides/invented.md, [this](sample/guides/invented.md) and [the site](https://example.org/a).');
    const links = within(shown).getAllByRole('link');
    expect(links.map((l) => l.textContent)).toEqual(['the site']);
    expect(links[0].getAttribute('target')).toBe('_blank');
    expect(links[0].getAttribute('rel')).toBe('noopener noreferrer');
    await click(within(shown).getByText('this'));
    expect(chatShown()).toBe(true);
  });

  const FENCE = '```';
  const CHART = 'flowchart LR\n  Active --> Overdue';
  const DIAGRAM = `${FENCE}mermaid\n${CHART}\n${FENCE}`;
  const draw = vi.mocked(mermaid.render);
  const shownAnswer = () => within(panel()).getByTestId('chat-answer');
  const settle = () => act(async () => new Promise<void>((resolve) => setTimeout(resolve, 20)));

  it('a diagram in an answer is drawn', async () => {
    const shown = await answer(`The states:\n\n${DIAGRAM}\n\nThat is all.`);
    expect(await within(shown).findByTestId('diagram')).toBeTruthy();
    expect(draw.mock.calls.map((c) => c[1])).toEqual([CHART]);
    expect(within(shown).getByRole('button', { name: 'Copy diagram source' })).toBeTruthy();
    expect(shown.textContent).not.toContain('flowchart LR');
  });

  it('a diagram has one frame, other code keeps its own', async () => {
    const shown = await answer(`${DIAGRAM}\n\n${FENCE}\nreturn loan\n${FENCE}`);
    expect((await within(shown).findByTestId('diagram')).closest('pre')).toBeNull();
    expect(within(shown).getByText('return loan').closest('pre')).toBeTruthy();
  });

  it('an unfinished diagram shows its source', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    for (const text of [`${FENCE}mermaid\n`, 'flowchart LR\n', '  Active -->']) {
      await calls[0].send({ type: 'text', text });
      await settle();
    }
    expect(within(shownAnswer()).getByText(/flowchart LR/).tagName).toBe('CODE');
    expect(draw).not.toHaveBeenCalled();
    expect(within(shownAnswer()).queryByText('Mermaid diagram error')).toBeNull();
    for (const name of ['Expand diagram', 'Download as SVG']) expect(within(shownAnswer()).queryByRole('button', { name })).toBeNull();
  });

  it('an expanded diagram stays open while the answer streams', async () => {
    stubDialog();
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: `${DIAGRAM}\n` });
    await click(await within(shownAnswer()).findByRole('button', { name: 'Expand diagram' }));
    const dialog = screen.getByRole('dialog', { name: 'Diagram' }) as HTMLDialogElement;
    fireEvent.keyDown(document.body, { key: '+' });
    const content = within(dialog).getByTestId('diagram-pane').firstElementChild as HTMLElement;
    const drawing = within(dialog).getByTestId('diagram');
    for (const text of ['\nMore ', 'text, ', `then ${DOCS[1].path}.`]) await calls[0].send({ type: 'text', text });
    await calls[0].send({ type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    expect(document.querySelector('dialog')).toBe(dialog);
    expect(dialog.open).toBe(true);
    expect(within(dialog).getByTestId('zoom-level').textContent).toBe('125 %');
    expect(content.isConnected).toBe(true);
    expect(within(dialog).getByTestId('diagram')).toBe(drawing); // not written again
    expect(content.style.transform).toContain('scale(1.25)');
  });

  it('a finished diagram is drawn once while the answer streams', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: `${DIAGRAM}\n` });
    const diagram = await within(shownAnswer()).findByTestId('diagram');
    for (const text of ['\nMore ', 'text, ', `then ${DOCS[1].path}.`]) await calls[0].send({ type: 'text', text });
    await settle();
    expect(draw).toHaveBeenCalledTimes(1);
    expect(within(shownAnswer()).getByTestId('diagram')).toBe(diagram); // the same element
  });

  it('an answer that ends inside a diagram shows its source', async () => {
    const calls = driveChat();
    await openChat();
    const open = { type: 'text', text: `${FENCE}mermaid\n${CHART}` } as const;
    const ends = [
      () => click(within(panel()).getByRole('button', { name: 'Stop' })),
      () => calls[1].send({ type: 'error', message: 'The model failed' }),
      () => calls[2].send({ type: 'done', sources: [], incomplete: true }),
    ];
    for (const [i, end] of ends.entries()) {
      await ask('q');
      await calls[i].send(open);
      await end();
      await settle();
      const last = within(panel()).getAllByTestId('chat-answer').at(-1)!;
      expect(within(last).getByText(/flowchart LR/).tagName).toBe('CODE');
    }
    expect(draw).not.toHaveBeenCalled();
    expect(within(panel()).queryByText('Mermaid diagram error')).toBeNull();
  });

  it('text after a broken diagram is still shown', async () => {
    vi.spyOn(console, 'error').mockImplementation(() => {});
    draw.mockRejectedValueOnce(new Error('Parse error on line 2'));
    const shown = await answer(`${DIAGRAM}\n\nThe text after it.`);
    expect(await within(shown).findByText('Parse error on line 2')).toBeTruthy();
    expect(within(shown).getByLabelText('Diagram source').textContent).toBe(CHART);
    expect(within(shown).getByText('The text after it.')).toBeTruthy();
  });

  it('code in an answer is highlighted and can be copied', async () => {
    const writeText = vi.fn();
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } });
    const shown = await answer(`${FENCE}java\nint loans = 1;\nreturn loans;\n${FENCE}`);
    const keyword = [...shown.querySelectorAll<HTMLElement>('code span')].find((e) => e.textContent === 'int');
    expect(keyword?.style.color).toBeTruthy();
    await click(within(shown).getByRole('button', { name: 'Copy code' }));
    expect(writeText).toHaveBeenCalledWith('int loans = 1;\nreturn loans;');
    vi.unstubAllGlobals();
  });

  it('an empty block is empty', async () => {
    const shown = await answer(`Code:\n\n${FENCE}java\n${FENCE}\n\n${DIAGRAM.replace(CHART, '')}`);
    expect(shown.textContent).not.toContain('undefined');
    expect(draw).not.toHaveBeenCalled();
    expect(within(shown).queryByText('Mermaid diagram error')).toBeNull();
  });

  it('plain code stays plain and an inline path stays a link', async () => {
    const shown = await answer(`Run \`renew\`, see \`${DOCS[1].path}\`.\n\n${FENCE}\nreturn loan\n${FENCE}`);
    expect(within(shown).getByText('renew').outerHTML).toBe('<code>renew</code>');
    expect(within(shown).getByText('return loan').outerHTML).toBe('<code>return loan\n</code>');
    expect(within(shown).queryByRole('button', { name: 'Copy code' })).toBeNull();
    await click(within(shown).getByRole('link', { name: DOCS[1].path }));
    expect(chatShown()).toBe(false);
    expect(await screen.findByRole('heading', { name: DOCS[1].path })).toBeTruthy();
  });

  it('a diagram that finishes while the document is shown is there in the chat', async () => {
    const calls = driveChat();
    await openChat();
    await ask('q');
    await calls[0].send({ type: 'text', text: `${FENCE}mermaid\n` });
    await show('Document');
    await calls[0].send({ type: 'text', text: `${CHART}\n${FENCE}` }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    await show('Chat');
    expect(await within(shownAnswer()).findByTestId('diagram')).toBeTruthy();
  });

  it('stays at the end when the conversation grows, unless the reader has scrolled up', async () => {
    let grow = () => {};
    vi.stubGlobal('ResizeObserver', class {
      constructor(callback: () => void) {
        grow = callback;
      }
      observe() {}
      disconnect() {}
    });
    await answer('An answer.');
    const log = within(panel()).getByRole('log');
    const scrollTo = vi.fn();
    log.scrollTo = scrollTo;
    Object.defineProperties(log, { scrollHeight: { value: 1000 }, clientHeight: { value: 400 } });
    grow(); // a diagram appears; a conversation that fitted never sent a scroll event
    expect(scrollTo).toHaveBeenLastCalledWith({ top: 1000 });
    // the event of the panel's own scrolling can arrive after the diagram made the content longer
    log.scrollTop = 300;
    fireEvent.scroll(log);
    grow();
    expect(scrollTo).toHaveBeenCalledTimes(2);
    scrollTo.mockClear();
    log.scrollTop = 100; // the reader scrolls up
    fireEvent.scroll(log);
    grow();
    expect(scrollTo).not.toHaveBeenCalled();
    log.scrollTop = 600; // and back to the end
    fireEvent.scroll(log);
    grow();
    expect(scrollTo).toHaveBeenCalledTimes(1);
    vi.unstubAllGlobals();
  });
});
