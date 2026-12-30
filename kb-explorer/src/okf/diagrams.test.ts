import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createElement } from 'react';
import { renderToStaticMarkup } from 'react-dom/server';
import ReactMarkdown from 'react-markdown';
import { isClosedFence, languageName, remarkOpenDiagrams } from './diagrams.ts';

test('a fence is closed by a last line of the same character that is long enough', () => {
  for (const closed of ['```mermaid\nA\n```', '```mermaid\nA\n````  ', '~~~mermaid\nA\n~~~', '```mermaid\n> A\n> ```', '```mermaid\n  A\n  ```', '```mermaid\n```', '```mermaid\r\nA\r\n```']) {
    assert.equal(isClosedFence(closed), true, closed);
  }
  for (const open of ['```mermaid', '```mermaid\nA', '```mermaid\nA\n', '```mermaid\nA\n``', '````mermaid\nA\n```', '```mermaid\nA\n~~~', '```mermaid\nA --> B```']) {
    assert.equal(isClosedFence(open), false, open);
  }
});

const html = (text: string) => renderToStaticMarkup(createElement(ReactMarkdown, { remarkPlugins: [remarkOpenDiagrams], children: text }));

test('an open mermaid block becomes plain code, a closed one stays a diagram', () => {
  assert.equal(html('```mermaid\nflowchart LR\n'), '<pre><code>flowchart LR\n</code></pre>');
  assert.match(html('```mermaid\nflowchart LR\n```\n\nmore'), /^<pre><code class="language-mermaid">flowchart LR\n<\/code><\/pre>/);
});

test('a language is the word at its start, for the plugin and for the code renderer', () => {
  for (const name of ['mermaid', 'mermaid{theme=dark}', 'mermaid:title']) assert.equal(languageName(name), 'mermaid');
  assert.equal(languageName('java'), 'java');
  assert.equal(languageName(undefined), undefined);
  assert.doesNotMatch(html('```mermaid{theme=dark}\nA'), /mermaid/);
});

test('blocks in quotes and lists are found', () => {
  assert.match(html('> ```mermaid\n> A\n> ```'), /language-mermaid/);
  assert.match(html('- a\n\n  ```mermaid\n  A\n  ```'), /language-mermaid/);
  assert.doesNotMatch(html('> ```mermaid\n> A'), /language-mermaid/);
});

test('only the last block can be open, and other languages are left alone', () => {
  const two = html('```mermaid\nA\n```\n\n```mermaid\nB');
  assert.equal(two.match(/language-mermaid/g)?.length, 1);
  assert.match(html('```java\nint a;'), /language-java/);
});
