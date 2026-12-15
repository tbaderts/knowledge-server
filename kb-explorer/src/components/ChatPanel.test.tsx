import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { QueryClient } from '@tanstack/react-query';
import App from '../App';
import { kbApi } from '../services/api';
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
vi.mock('mermaid', () => ({ default: { initialize: vi.fn(), render: vi.fn(async () => ({ svg: '<svg></svg>' })) } }));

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

const panel = () => screen.getByRole('complementary', { name: 'Chat' });
const question = () => within(panel()).getByRole('textbox', { name: 'Question for the knowledge base' }) as HTMLInputElement;

const tree = () => screen.getByRole('complementary', { name: 'Documents' });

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
    expect(panel()).toBeTruthy(); // the chat stays open beside the document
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
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[1].path)}`);
    await openChat();
    await act(async () => {
      fireEvent.click(within(panel()).getByRole('button', { name: /Summarise this document/ }));
    });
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

  it('closing the panel brings back the page outline and keeps the conversation', async () => {
    const calls = driveChat();
    window.history.replaceState(null, '', `/?doc=${encodeURIComponent(DOCS[0].path)}`);
    await openChat();
    expect(screen.queryByRole('complementary', { name: 'On this page' })).toBeNull();
    await ask('q');
    await calls[0].send({ type: 'text', text: 'kept' }, { type: 'done', sources: [], incomplete: false });
    await calls[0].end();
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
    });
    expect(screen.queryByRole('complementary', { name: 'Chat' })).toBeNull();
    expect(screen.getByRole('complementary', { name: 'On this page' })).toBeTruthy();
    await act(async () => {
      fireEvent.click(screen.getByRole('button', { name: 'Chat' }));
    });
    expect(within(panel()).getByTestId('chat-answer').textContent).toContain('kept');
  });
});
