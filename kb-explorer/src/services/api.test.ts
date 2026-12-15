import { test } from 'node:test';
import assert from 'node:assert/strict';
import { kbApi } from './api.ts';

function captureFetch(body: unknown = []): string[] {
  const urls: string[] = [];
  globalThis.fetch = (async (url: string | URL) => {
    urls.push(String(url));
    return new Response(JSON.stringify(body), { status: 200 });
  }) as typeof fetch;
  return urls;
}

test('search functions send filterType and filterTag', async () => {
  const urls = captureFetch();
  await kbApi.searchKeyword('loans', 20, { type: 'Capability', tag: 'intake' });
  await kbApi.searchSemantic('loans', 20, { type: 'Requirement' });
  await kbApi.searchHybrid('loans', 20, { tag: 'fees' });
  await kbApi.searchHybrid('loans', 20);
  assert.match(urls[0], /\/search\/keyword\?query=loans&topK=20&filterType=Capability&filterTag=intake$/);
  assert.match(urls[1], /\/search\/semantic\?query=loans&topK=20&filterType=Requirement$/);
  assert.match(urls[2], /\/search\/hybrid\?query=loans&topK=20&filterTag=fees$/);
  assert.match(urls[3], /\/search\/hybrid\?query=loans&topK=20$/);
});

test('getLinks asks the links endpoint for the document', async () => {
  const urls = captureFetch({ outgoing: [{ target: 'a.md', exists: true }], backlinks: ['b.md'] });
  const links = await kbApi.getLinks('sample/capabilities/loan checkout.md');
  assert.match(urls[0], /\/documents\/links\?path=sample%2Fcapabilities%2Floan\+checkout\.md$/);
  assert.deepEqual(links.backlinks, ['b.md']);
});

test('getRelations asks the relations endpoint for the document', async () => {
  const body = {
    names: ['Fines'],
    outgoing: [{ relation: 'depends on', target: 'sample/a.md', title: 'A', targetText: 'a' }],
    incoming: [{ relation: 'constrains', source: 'sample/b.md', title: 'B' }],
  };
  const urls = captureFetch(body);
  const relations = await kbApi.getRelations('sample/concepts/late fees.md');
  assert.match(urls[0], /\/documents\/relations\?path=sample%2Fconcepts%2Flate\+fees\.md$/);
  assert.deepEqual(relations, body);
});

test('getRelations fails when the server does not know the endpoint', async () => {
  globalThis.fetch = (async () => new Response('', { status: 404 })) as typeof fetch;
  await assert.rejects(() => kbApi.getRelations('sample/a.md'), /Failed to load relations for: sample\/a\.md/);
});

test('search functions send the repository filter; listRepositories asks /repositories', async () => {
  const urls = captureFetch([{ name: 'sample', available: true, documentCount: 3 }]);
  await kbApi.searchHybrid('loans', 20, { repository: 'handbook' });
  await kbApi.listDocuments('handbook');
  const repos = await kbApi.listRepositories();
  assert.match(urls[0], /\/search\/hybrid\?query=loans&topK=20&repository=handbook$/);
  assert.match(urls[1], /\/documents\?repository=handbook$/);
  assert.match(urls[2], /\/repositories$/);
  assert.deepEqual(repos, [{ name: 'sample', available: true, documentCount: 3 }]);
});

test('the API base is relative by default, so a proxy serves it', async () => {
  const urls = captureFetch();
  await kbApi.listDocuments();
  assert.equal(urls[0], '/api/kb/documents');
});

/** A streamed response whose body arrives in the given chunks. */
function streamFetch(chunks: string[], status = 200, contentType = 'text/event-stream') {
  const calls: { url: string; init?: RequestInit }[] = [];
  globalThis.fetch = (async (url: string | URL, init?: RequestInit) => {
    calls.push({ url: String(url), init });
    const body = new ReadableStream({
      start(controller) {
        chunks.forEach((c) => controller.enqueue(new TextEncoder().encode(c)));
        controller.close();
      },
    });
    return new Response(body, { status, headers: { 'Content-Type': contentType } });
  }) as typeof fetch;
  return calls;
}

test('chat posts the conversation and hands over each event as it is parsed, across chunk borders', async () => {
  const calls = streamFetch(['event: text\ndata: {"text":"Re', 'newals"}\n\nevent: tool\ndata: {"name":"searchKnowledgeBase"}\n\n', 'event: done\ndata: {"sources":["sample/a.md"],"incomplete":false}']);
  const events: unknown[] = [];
  await kbApi.chat([{ role: 'user', content: 'q' }], new AbortController().signal, (e) => events.push(e));
  assert.match(calls[0].url, /\/api\/kb\/chat$/);
  assert.equal(calls[0].init?.method, 'POST');
  assert.deepEqual(JSON.parse(String(calls[0].init?.body)), { messages: [{ role: 'user', content: 'q' }] });
  assert.ok(calls[0].init?.signal, 'the request can be aborted');
  assert.deepEqual(events, [
    { type: 'text', text: 'Renewals' },
    { type: 'tool', name: 'searchKnowledgeBase' },
    { type: 'done', sources: ['sample/a.md'], incomplete: false },
  ]);
});

test('chat rejects with the Problem detail of a non-2xx answer', async () => {
  streamFetch([JSON.stringify({ title: 'Chat unavailable', detail: 'Chat is not enabled' })], 503, 'application/problem+json');
  await assert.rejects(kbApi.chat([{ role: 'user', content: 'q' }], new AbortController().signal, () => {}), /Chat is not enabled \(HTTP 503\)/);
});

test('chatStatus reads the status endpoint', async () => {
  const urls = captureFetch({ available: false, model: null, reason: 'Chat is not enabled' });
  const status = await kbApi.chatStatus();
  assert.match(urls[0], /\/api\/kb\/chat\/status$/);
  assert.deepEqual(status, { available: false, model: null, reason: 'Chat is not enabled' });
});
