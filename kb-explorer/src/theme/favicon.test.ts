// favicon.test.ts - The browser tab shows the project's mark (KS-0023), not the build tool's logo.
// Vite copies `public/` into the build as it is, so the file linked from index.html is checked there.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..', '..');

test('the tab shows the mark', () => {
  const html = readFileSync(join(ROOT, 'index.html'), 'utf8');
  const icons = [...html.matchAll(/<link rel="icon"[^>]*href="\/([^"]+)"/g)].map((m) => m[1]);
  assert.equal(icons.length, 1);
  assert.ok(!existsSync(join(ROOT, 'public', 'vite.svg')), 'public/vite.svg is still copied into the build');
  const svg = readFileSync(join(ROOT, 'public', icons[0]), 'utf8');
  // Simplified for small sizes: heavier brackets and the passage, no lines of text.
  assert.match(svg, /<path d="M20 9H9V55H20M44 9H55V55H44"/);
  assert.match(svg, /<rect x="18" y="25" width="28" height="14" rx="3" fill="#f5b544"\/>/);
});
