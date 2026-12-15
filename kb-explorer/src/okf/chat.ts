import type { ChatMessage, ChatStreamEvent } from '../types/index.ts';

/**
 * The chat session: the conversation with the knowledge base, as a pure reducer so its rules
 * (streaming, stop, clear, late answers ignored) are testable without a DOM. `request` numbers each
 * question; an event for another request, or arriving after Stop, is ignored.
 */

/** Earlier question/answer pairs sent with a new question: 10, plus the question, is 21 messages. */
export const CHAT_HISTORY_EXCHANGES = 10;

export interface ChatTurn {
  id: number;
  role: 'user' | 'assistant';
  text: string;
  /** An answer's documents, as the server listed them in its final event. */
  sources: string[];
  status: 'streaming' | 'done' | 'stopped' | 'failed';
  /** The step limit ended the answer early. */
  incomplete: boolean;
  error?: string;
  /** The tool the model is using right now, while the answer streams. */
  activity?: string;
}

export interface ChatState {
  turns: ChatTurn[];
  running: boolean;
  /** Increments with every question (and with Clear); the answer's events carry it. */
  request: number;
}

export type ChatAction =
  | { type: 'asked'; question: string }
  | { type: 'event'; request: number; event: ChatStreamEvent }
  | { type: 'failed'; request: number; message: string }
  | { type: 'stopped' }
  | { type: 'cleared' };

export const INITIAL_CHAT: ChatState = { turns: [], running: false, request: 0 };

let nextId = 0;

/** Applies `patch` to the answer being streamed: the last turn. */
const updateAnswer = (s: ChatState, patch: Partial<ChatTurn>, running = s.running): ChatState => {
  const last = s.turns.at(-1);
  if (!last || last.role !== 'assistant') return s;
  return { ...s, running, turns: [...s.turns.slice(0, -1), { ...last, ...patch }] };
};

export function chatSession(s: ChatState, action: ChatAction): ChatState {
  switch (action.type) {
    case 'asked': {
      const question: ChatTurn = { id: ++nextId, role: 'user', text: action.question, sources: [], status: 'done', incomplete: false };
      const answer: ChatTurn = { id: ++nextId, role: 'assistant', text: '', sources: [], status: 'streaming', incomplete: false };
      return { turns: [...s.turns, question, answer], running: true, request: s.request + 1 };
    }
    case 'event': {
      if (action.request !== s.request || !s.running) return s;
      const answer = s.turns.at(-1)!;
      const e = action.event;
      switch (e.type) {
        case 'text':
          return updateAnswer(s, { text: answer.text + e.text, activity: undefined });
        case 'tool':
          return updateAnswer(s, { activity: e.name });
        case 'done':
          return updateAnswer(s, { status: 'done', sources: e.sources, incomplete: e.incomplete, activity: undefined }, false);
        case 'error':
          return updateAnswer(s, { status: 'failed', error: e.message, activity: undefined }, false);
      }
      return s;
    }
    case 'failed':
      if (action.request !== s.request || !s.running) return s;
      return updateAnswer(s, { status: 'failed', error: action.message, activity: undefined }, false);
    case 'stopped':
      if (!s.running) return s;
      return updateAnswer(s, { status: 'stopped', activity: undefined }, false);
    case 'cleared':
      // Moving past the current request drops an answer still in flight.
      return { turns: [], running: false, request: s.request + 1 };
  }
}

/**
 * The conversation sent with a new question: the answered exchanges (an answer with no text, e.g. a
 * failed one, is left out with its question), the last CHAT_HISTORY_EXCHANGES of them, then the question.
 */
export function historyFor(turns: ChatTurn[], question: string): ChatMessage[] {
  const exchanges: ChatMessage[][] = [];
  for (let i = 0; i + 1 < turns.length; i++) {
    const [q, a] = [turns[i], turns[i + 1]];
    if (q.role === 'user' && a.role === 'assistant') {
      if (a.text.trim()) exchanges.push([{ role: 'user', content: q.text }, { role: 'assistant', content: a.text }]);
      i++;
    }
  }
  return [...exchanges.slice(-CHAT_HISTORY_EXCHANGES).flat(), { role: 'user', content: question }];
}

/** The question "Summarise this document" sends. */
export function summariseQuestion(path: string): string {
  return `Summarise the knowledge base document \`${path}\`. Read it first.`;
}

const EVENT_TYPES = new Set(['text', 'tool', 'done', 'error']);

/**
 * Splits server-sent events off a buffer of the response text: the complete events (blocks ended
 * by a blank line) and the rest, an incomplete block to prepend to the next chunk. Comments,
 * unknown event names and data that is not JSON are skipped.
 */
export function parseSse(buffer: string): { events: ChatStreamEvent[]; rest: string } {
  const normalised = buffer.replace(/\r\n?/g, '\n');
  const blocks = normalised.split('\n\n');
  const rest = blocks.pop() ?? '';
  const events: ChatStreamEvent[] = [];
  for (const block of blocks) {
    let name = 'message';
    const data: string[] = [];
    for (const line of block.split('\n')) {
      if (line.startsWith(':')) continue;
      const colon = line.indexOf(':');
      const field = colon < 0 ? line : line.slice(0, colon);
      const value = colon < 0 ? '' : line.slice(colon + 1).replace(/^ /, '');
      if (field === 'event') name = value;
      else if (field === 'data') data.push(value);
    }
    if (!EVENT_TYPES.has(name) || data.length === 0) continue;
    try {
      events.push({ type: name, ...JSON.parse(data.join('\n')) } as ChatStreamEvent);
    } catch {
      // not JSON: not one of ours
    }
  }
  return { events, rest };
}
