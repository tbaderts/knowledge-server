import { test } from 'node:test';
import assert from 'node:assert/strict';
import { citationForHref, citationPattern, rehypeCitations, type HastNode } from './citations.ts';

const RENEWALS = 'sample/guides/renewals.md';
const SPACED = 'sample/guides/loan checkout.md';
const HASH = 'sample/C# guide.md';
const PATHS = [RENEWALS, SPACED, HASH, 'sample/a+b (c).md', 'sample/guides/renewals.markdown'];
const KNOWN = new Set(PATHS);

const text = (value: string): HastNode => ({ type: 'text', value });
const element = (tagName: string, ...children: HastNode[]): HastNode => ({ type: 'element', tagName, properties: {}, children });

/** The tree after the plugin, as compact text: links are [text](href), other elements <tag>…</tag>. */
function linked(...children: HastNode[]): string {
  const tree: HastNode = { type: 'root', children };
  rehypeCitations(citationPattern(PATHS))()(tree);
  const show = (n: HastNode): string => {
    if (n.type === 'text') return n.value!;
    const inner = (n.children ?? []).map(show).join('');
    if (n.type === 'root') return inner;
    return n.tagName === 'a' ? `[${inner}](${n.properties?.href})` : `<${n.tagName}>${inner}</${n.tagName}>`;
  };
  return show(tree);
}

test('known paths in text and inline code become links', () => {
  assert.equal(linked(element('p', text(`See ${RENEWALS}.`))), `<p>See [${RENEWALS}](${RENEWALS}).</p>`);
  assert.equal(linked(element('p', element('code', text(RENEWALS)))), `<p><code>[${RENEWALS}](${RENEWALS})</code></p>`);
  assert.equal(linked(text(`(${RENEWALS}, ${RENEWALS})`)), `([${RENEWALS}](${RENEWALS}), [${RENEWALS}](${RENEWALS}))`);
});

test('an anchor belongs to the citation', () => {
  assert.equal(linked(text(`${RENEWALS}#how-it-works, then`)), `[${RENEWALS}#how-it-works](${RENEWALS}#how-it-works), then`);
});

test('paths with spaces and pattern characters match literally', () => {
  assert.equal(linked(text(`in ${SPACED} too`)), `in [${SPACED}](sample/guides/loan%20checkout.md) too`);
  assert.equal(linked(text('sample/a+b (c).md')), '[sample/a+b (c).md](sample/a+b%20(c).md)');
  assert.equal(linked(text('sample/aab (c).md')), 'sample/aab (c).md');
});

test('a path with # is a document, not an anchor', () => {
  assert.equal(linked(text(`${HASH}#intro`)), `[${HASH}#intro](sample/C%23%20guide.md#intro)`);
  assert.deepEqual(citationForHref('sample/C%23%20guide.md#intro', KNOWN), { path: HASH, anchor: 'intro' });
});

test('only a whole known path matches', () => {
  for (const other of ['sample/guides/unknown.md', `other/${RENEWALS}`, `../${RENEWALS}`, `${RENEWALS}x`, `${RENEWALS}.bak`, `my-${RENEWALS}`, 'renewals.md']) {
    assert.equal(linked(text(other)), other);
  }
  assert.equal(linked(text('sample/guides/renewals.markdown')), '[sample/guides/renewals.markdown](sample/guides/renewals.markdown)');
});

test('fenced code and existing links stay as they are', () => {
  assert.equal(linked(element('pre', element('code', text(RENEWALS)))), `<pre><code>${RENEWALS}</code></pre>`);
  const link: HastNode = { type: 'element', tagName: 'a', properties: { href: 'https://example.org' }, children: [text(RENEWALS)] };
  assert.equal(linked(link), `[${RENEWALS}](https://example.org)`);
});

test('without documents there is no pattern and nothing changes', () => {
  assert.equal(citationPattern([]), null);
  const tree: HastNode = { type: 'root', children: [text(RENEWALS)] };
  rehypeCitations(null)()(tree);
  assert.deepEqual(tree, { type: 'root', children: [text(RENEWALS)] });
});

test('a link names a known document or nothing', () => {
  assert.deepEqual(citationForHref(RENEWALS, KNOWN), { path: RENEWALS });
  assert.deepEqual(citationForHref(`${RENEWALS}#how-it-works`, KNOWN), { path: RENEWALS, anchor: 'how-it-works' });
  assert.deepEqual(citationForHref(`${RENEWALS}#%C3%BCbersicht`, KNOWN), { path: RENEWALS, anchor: 'übersicht' });
  assert.deepEqual(citationForHref('sample/guides/loan%20checkout.md', KNOWN), { path: SPACED });
  for (const href of ['', '#how', 'sample/guides/unknown.md', 'https://example.org/a.md', '%E0%A4%A']) {
    assert.equal(citationForHref(href, KNOWN), null);
  }
});
