import { test } from 'node:test';
import assert from 'node:assert/strict';
import { CHAT_HISTORY_EXCHANGES, INITIAL_CHAT, chatSession, historyFor, parseSse, summariseQuestion, type ChatAction, type ChatState } from './chat.ts';

const run = (...actions: ChatAction[]): ChatState => actions.reduce(chatSession, INITIAL_CHAT);

test('parseSse reads complete events and keeps a partial one for the next chunk', () => {
  const first = parseSse('event: text\ndata: {"text":"Hel"}\n\nevent: text\ndata: {"text":"lo"}\n\nevent: do');
  assert.deepEqual(first.events, [
    { type: 'text', text: 'Hel' },
    { type: 'text', text: 'lo' },
  ]);
  const second = parseSse(`${first.rest}ne\ndata:{"sources":["sample/a.md"],"incomplete":false}\n\n`);
  assert.deepEqual(second.events, [{ type: 'done', sources: ['sample/a.md'], incomplete: false }]);
  assert.equal(second.rest, '');
});

test('parseSse handles CRLF, tool and error events, and skips unknown or broken ones', () => {
  const { events } = parseSse(
    'event:tool\r\ndata:{"name":"searchKnowledgeBase"}\r\n\r\n' +
      ': a comment\n\n' +
      'event: ping\ndata: {}\n\n' +
      'event: text\ndata: not json\n\n' +
      'event: error\ndata: {"message":"The chat model is unreachable"}\n\n',
  );
  assert.deepEqual(events, [
    { type: 'tool', name: 'searchKnowledgeBase' },
    { type: 'error', message: 'The chat model is unreachable' },
  ]);
});

test('asking adds the question and a streaming answer; text, tool and done fill the answer', () => {
  const s = run(
    { type: 'asked', question: 'How do renewals work?' },
    { type: 'event', request: 1, event: { type: 'tool', name: 'searchKnowledgeBase' } },
  );
  assert.equal(s.turns[1].activity, 'searchKnowledgeBase', 'shown while the tool runs');
  const t = run(
    { type: 'asked', question: 'How do renewals work?' },
    { type: 'event', request: 1, event: { type: 'tool', name: 'searchKnowledgeBase' } },
    { type: 'event', request: 1, event: { type: 'text', text: 'A renewal ' } },
    { type: 'event', request: 1, event: { type: 'text', text: 'moves the loan.' } },
  );
  assert.equal(t.running, true);
  assert.equal(t.request, 1);
  assert.deepEqual(t.turns.map((x) => [x.role, x.text]), [['user', 'How do renewals work?'], ['assistant', 'A renewal moves the loan.']]);
  assert.equal(t.turns[1].activity, undefined, 'the answer text replaces the activity');
  const done = chatSession(s, { type: 'event', request: 1, event: { type: 'done', sources: ['sample/a.md'], incomplete: true } });
  assert.equal(done.running, false);
  assert.deepEqual([done.turns[1].status, done.turns[1].sources, done.turns[1].incomplete, done.turns[1].activity], ['done', ['sample/a.md'], true, undefined]);
});

test('an error event or a failed request marks the answer failed with the message', () => {
  const s = run({ type: 'asked', question: 'q' }, { type: 'event', request: 1, event: { type: 'error', message: 'model down' } });
  assert.deepEqual([s.running, s.turns[1].status, s.turns[1].error], [false, 'failed', 'model down']);
  const f = run({ type: 'asked', question: 'q' }, { type: 'failed', request: 1, message: 'HTTP 503' });
  assert.deepEqual([f.running, f.turns[1].status, f.turns[1].error], [false, 'failed', 'HTTP 503']);
});

test('stop keeps the partial answer; later events of that request are ignored', () => {
  const s = run(
    { type: 'asked', question: 'q' },
    { type: 'event', request: 1, event: { type: 'text', text: 'partial' } },
    { type: 'stopped' },
  );
  assert.deepEqual([s.running, s.turns[1].status, s.turns[1].text], [false, 'stopped', 'partial']);
  const late = chatSession(s, { type: 'event', request: 1, event: { type: 'text', text: ' more' } });
  assert.equal(late, s);
});

test('clear empties the conversation and ignores the answer still in flight', () => {
  const s = run({ type: 'asked', question: 'q' }, { type: 'cleared' });
  assert.deepEqual([s.turns, s.running], [[], false]);
  assert.ok(s.request > 1);
  assert.equal(chatSession(s, { type: 'event', request: 1, event: { type: 'done', sources: [], incomplete: false } }), s);
  assert.equal(chatSession(s, { type: 'failed', request: 1, message: 'x' }), s);
});

test('historyFor sends the last 10 answered exchanges and the new question', () => {
  let s = INITIAL_CHAT;
  for (let i = 0; i < 12; i++) {
    s = chatSession(s, { type: 'asked', question: `q${i}` });
    s = chatSession(s, { type: 'event', request: s.request, event: { type: 'text', text: `a${i}` } });
    s = chatSession(s, { type: 'event', request: s.request, event: { type: 'done', sources: [], incomplete: false } });
  }
  // an exchange without an answer text is left out
  s = chatSession(s, { type: 'asked', question: 'unanswered' });
  s = chatSession(s, { type: 'failed', request: s.request, message: 'x' });
  const history = historyFor(s.turns, 'new');
  assert.equal(CHAT_HISTORY_EXCHANGES, 10);
  assert.equal(history.length, 21);
  assert.deepEqual(history[0], { role: 'user', content: 'q2' });
  assert.deepEqual(history[1], { role: 'assistant', content: 'a2' });
  assert.deepEqual(history.at(-1), { role: 'user', content: 'new' });
  assert.deepEqual(historyFor([], 'first'), [{ role: 'user', content: 'first' }]);
});

test('summariseQuestion names the document', () => {
  assert.equal(summariseQuestion('sample/guides/renewals.md'), 'Summarise the knowledge base document `sample/guides/renewals.md`. Read it first.');
});
