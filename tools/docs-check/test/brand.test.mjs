// The logo files (KS-0023): one mark and one lettering in every file, self-contained, and the banner
// at the top of the README.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const REPO = fileURLToPath(new URL('../../../', import.meta.url));
const read = (rel) => readFileSync(`${REPO}${rel}`, 'utf8');
const NAMED = ['banner', 'logo-dark', 'logo-light', 'link-preview'].map((n) => `.github/readme/${n}.svg`);
const FAVICON = 'kb-explorer/public/favicon.svg';

/** The `d` of every filled path: the letters. The mark's own paths are stroked. */
const lettering = (svg) => [...svg.matchAll(/<path d="([^"]+)" fill="#[0-9a-f]{6}"\/>/g)].map((m) => m[1]);

/** A path without position and scale: its commands, and its points relative to the first, in units of its width. */
function shape(d) {
  const points = [];
  let [x, y] = [0, 0];
  for (const [, cmd, args] of d.matchAll(/([A-Z])([^A-Z]*)/g)) {
    const n = (args.match(/-?[\d.]+/g) ?? []).map(Number);
    if (cmd === 'H') points.push([x = n[0], y]);
    else if (cmd === 'V') points.push([x, y = n[0]]);
    else for (let i = 0; i < n.length; i += 2) points.push([x = n[i], y = n[i + 1]]);
  }
  const xs = points.map((p) => p[0]);
  const width = Math.max(...xs) - Math.min(...xs);
  return { commands: d.replace(/[^A-Z]/g, ''), points: points.map(([px, py]) => [(px - points[0][0]) / width, (py - points[0][1]) / width]) };
}

function assertSameShape(actual, expected, where) {
  assert.equal(actual.commands, expected.commands, `${where}: other outlines`);
  actual.points.forEach((p, i) => p.forEach((v, axis) => assert.ok(Math.abs(v - expected.points[i][axis]) < 0.002, `${where}: point ${i} differs`)));
}

test('the name is the same outlines everywhere', () => {
  const [first, ...others] = NAMED.map((f) => [f, lettering(read(f)).slice(0, 2).map(shape)]);
  assert.equal(first[1].length, 2, 'the name is two words');
  for (const [file, words] of others) {
    assert.equal(words.length, 2, file);
    words.forEach((w, i) => assertSameShape(w, first[1][i], file));
  }
  for (const f of NAMED) {
    for (const [, text] of read(f).matchAll(/<text[^>]*>([^<]*)</g)) assert.doesNotMatch(text, /knowledge server/i, f);
  }
});

test('every logo file is titled and self-contained', () => {
  for (const f of [...NAMED, FAVICON]) {
    const svg = read(f);
    assert.match(svg, /<title>[^<]*Knowledge Server[^<]*<\/title>/, f);
    assert.doesNotMatch(svg, /<(image|script|style|use|foreignObject)\b|@font-face|@import|url\(|href\s*=/i, f);
  }
});

test('the link preview is 1280 × 640', () => {
  assert.match(read('.github/readme/link-preview.svg'), /^<svg [^>]*viewBox="0 0 1280 640" width="1280" height="640"/);
});

test('the README opens with the banner', () => {
  const readme = read('README.md');
  const [first] = readme.matchAll(/<img\b[^>]*>|!\[[^\]]*\]\([^)]*\)/g);
  assert.match(first[0], /src="\.github\/readme\/banner\.svg"/);
  assert.match(first[0], /alt="Knowledge Server: [^"]*section-level search[^"]*"/);
  assert.ok(first.index < readme.search(/^\w/m), 'text stands before the banner');
});

test('the mark is the same drawing everywhere', () => {
  // The brackets and the two lines, then the passage's place and size.
  const mark = ['M19 8H8V56H19M45 8H56V56H45', 'M20 20H44M20 44H36', 'x="16" y="26.5" width="32" height="11" rx="2.5"'];
  for (const f of [...NAMED, 'kb-explorer/src/components/KbLogo.tsx']) {
    for (const part of mark) assert.ok(read(f).includes(part), `${f} lacks ${part}`);
  }
});

test('the banner does not stand in for a diagram', () => {
  const { minSvg } = JSON.parse(read('tools/docs-check/docs-check.config.json')).root;
  assert.equal(minSvg, 3, 'the banner and the two diagrams: architecture and request flow');
});
