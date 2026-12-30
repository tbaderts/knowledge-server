import { test } from 'node:test';
import assert from 'node:assert/strict';
import { decorateHits, resultCount, searchParams } from './search.ts';
import { DOCS } from './fixtures.ts';

test('decorates hits from the document list (unknown paths get their file name as title)', () => {
  const hits = decorateHits([
    { path: 'sample/capabilities/loan-checkout.md', score: 1, snippet: 's' },
    { path: 'sample/functional-requirements/FR-002-validate.md', score: 0.5, snippet: 't' },
    { path: 'elsewhere/unknown.md', score: 0.1, snippet: 'u' },
  ], DOCS);
  assert.deepEqual(hits.map((h) => [h.title, h.type, h.status, h.trustTier]), [
    ['Loan Checkout', 'Capability', 'draft', 'unverified'],
    ['Validate', 'Requirement', 'draft', 'human-reviewed'],
    ['unknown', undefined, undefined, undefined],
  ]);
  assert.equal(hits[0].snippet, 's', 'hit fields are kept');
});

test('search params carry type and tag filters', () => {
  assert.equal(searchParams('loans', 20, { type: 'Capability', tag: 'intake' }).toString(),
    'query=loans&topK=20&filterType=Capability&filterTag=intake');
  assert.equal(searchParams('loans', 20, {}).toString(), 'query=loans&topK=20');
  assert.equal(searchParams('loans', 20, { type: '', tag: '  ' }).toString(), 'query=loans&topK=20');
});

test('search params carry the repository filter; hits carry their repository', () => {
  assert.equal(searchParams('q', 5, { repository: ' handbook ' }).toString(), 'query=q&topK=5&repository=handbook');
  const [known, other] = decorateHits([
    { path: 'sample/capabilities/loan-checkout.md', score: 1, snippet: 's' },
    { path: 'handbook/guides/setup.md', score: 0.5, snippet: 't' },
  ], DOCS);
  assert.equal(known.repository, 'sample');
  assert.equal(other.repository, 'handbook');
});

test('resultCount names the sections found and the documents they are in', () => {
  assert.equal(resultCount([{ path: 'kb/a.md' }, { path: 'kb/b.md' }, { path: 'kb/a.md' }]), '3 sections in 2 documents');
  assert.equal(resultCount([{ path: 'kb/a.md' }, { path: 'kb/a.md' }]), '2 sections in 1 document');
  assert.equal(resultCount([{ path: 'kb/a.md' }]), '1 section in 1 document');
});
