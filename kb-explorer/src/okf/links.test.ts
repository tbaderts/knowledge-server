import { test } from 'node:test';
import assert from 'node:assert/strict';
import { resolveDocLink, classifySource, slugify, docFromLocation, locationForDoc } from './links.ts';

test('deep links: ?doc=<path>#anchor round-trips', () => {
  const path = 'sample/capabilities/loan checkout.md';
  const url = locationForDoc(path, 'summary');
  assert.equal(url, '?doc=sample%2Fcapabilities%2Floan+checkout.md#summary');
  assert.deepEqual(docFromLocation('?doc=sample%2Fcapabilities%2Floan+checkout.md', '#summary'), { path, anchor: 'summary' });
  assert.deepEqual(docFromLocation('', ''), { path: null, anchor: undefined });
  assert.equal(locationForDoc(path), '?doc=sample%2Fcapabilities%2Floan+checkout.md');
});

test('heading slugs match markdown anchors', () => {
  assert.equal(slugify('1. Introduction'), '1-introduction');
  assert.equal(slugify('Loan State & Renewal State'), 'loan-state--renewal-state');
  assert.equal(slugify('`LoanCreateCmd` (REST)'), 'loancreatecmd-rest');
  assert.equal(slugify('Ä Übersicht'), 'ä-übersicht');
});

const FROM = 'sample/capabilities/loan-checkout.md';

test('relative links resolve against the document folder', () => {
  assert.deepEqual(resolveDocLink(FROM, '../functional-requirements/FR-001-check-out-a-copy.md'),
    { kind: 'doc', path: 'sample/functional-requirements/FR-001-check-out-a-copy.md' });
  assert.deepEqual(resolveDocLink(FROM, 'loan-request.md'),
    { kind: 'doc', path: 'sample/capabilities/loan-request.md' });
  assert.deepEqual(resolveDocLink(FROM, './loan-request.md'),
    { kind: 'doc', path: 'sample/capabilities/loan-request.md' });
});

test('root links resolve against the bundle root, anchors are kept', () => {
  assert.deepEqual(resolveDocLink(FROM, '/domain/loan.md#persistence'),
    { kind: 'doc', path: 'sample/domain/loan.md', anchor: 'persistence' });
  assert.deepEqual(resolveDocLink(FROM, '../domain/loan-state.md?x=1#states'),
    { kind: 'doc', path: 'sample/domain/loan-state.md', anchor: 'states' });
});

test('folder links resolve to the folder index', () => {
  assert.deepEqual(resolveDocLink(FROM, '../domain/'), { kind: 'doc', path: 'sample/domain/index.md' });
  assert.deepEqual(resolveDocLink(FROM, '../domain'), { kind: 'doc', path: 'sample/domain/index.md' });
});

test('anchors stay in the document, external links stay external', () => {
  assert.deepEqual(resolveDocLink(FROM, '#summary'), { kind: 'anchor', anchor: 'summary' });
  assert.deepEqual(resolveDocLink(FROM, 'https://example.com/x.md'), { kind: 'external', href: 'https://example.com/x.md' });
  assert.deepEqual(resolveDocLink(FROM, 'mailto:team@example.com'), { kind: 'external', href: 'mailto:team@example.com' });
});

test('links leaving the bundle are not in-app links', () => {
  assert.equal(resolveDocLink(FROM, '../../loan-service/README.md'), null);
  assert.equal(resolveDocLink(FROM, ''), null);
});

test('percent-encoded paths are decoded', () => {
  assert.deepEqual(resolveDocLink(FROM, '../domain/concepts/loan%20lifecycle.md'),
    { kind: 'doc', path: 'sample/domain/concepts/loan lifecycle.md' });
});

test('only markdown documents and folders are in-app links', () => {
  // a dotted folder needs a trailing slash; other files (images, yml) are not documents
  assert.deepEqual(resolveDocLink(FROM, '../v1.2/'), { kind: 'doc', path: 'sample/v1.2/index.md' });
  assert.equal(resolveDocLink(FROM, '../illustrations/diagram.png'), null);
  assert.equal(resolveDocLink(FROM, '../config.yml'), null);
  assert.deepEqual(resolveDocLink(FROM, 'notes.markdown'), { kind: 'doc', path: 'sample/capabilities/notes.markdown' });
});

test('only http, https and mailto sources are links', () => {
  assert.deepEqual(classifySource(FROM, 'javascript:alert(1)'), { kind: 'text', value: 'javascript:alert(1)' });
  assert.deepEqual(classifySource(FROM, 'data:text/html,x'), { kind: 'text', value: 'data:text/html,x' });
  assert.deepEqual(classifySource(FROM, 'mailto:team@example.com'), { kind: 'url', href: 'mailto:team@example.com' });
  assert.deepEqual(classifySource(FROM, 'http://example.com'), { kind: 'url', href: 'http://example.com' });
});

test('sources are classified as bundle documents, repository paths, URLs or text', () => {
  assert.deepEqual(classifySource(FROM, '/capabilities/loan-query.md'),
    { kind: 'doc', path: 'sample/capabilities/loan-query.md' });
  assert.deepEqual(classifySource(FROM, 'repo:loan-service/src/main/java/Foo.java'),
    { kind: 'repo', path: 'loan-service/src/main/java/Foo.java' });
  assert.deepEqual(classifySource(FROM, 'https://github.com/x'), { kind: 'url', href: 'https://github.com/x' });
  assert.deepEqual(classifySource(FROM, 'BigQuery dataset lending.loans'), { kind: 'text', value: 'BigQuery dataset lending.loans' });
});
