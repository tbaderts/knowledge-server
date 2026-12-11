// Rule tests for docs-check (KS-0005): each test copies the valid fixture, breaks one thing and
// expects exactly that rule to report it with the file name.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync, mkdirSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { spawnSync } from 'node:child_process';
import { checkRepo } from '../docs-check.mjs';

const here = (p) => fileURLToPath(new URL(p, import.meta.url));
const VALID = here('./fixtures/valid/');
const CLI = here('../docs-check.mjs');

/** Copy the valid fixture to a temp dir and apply edits ({ path: content | fn(old) | null }). */
function tree(edits = {}) {
  const dir = mkdtempSync(join(tmpdir(), 'docs-check-'));
  cpSync(VALID, dir, { recursive: true });
  for (const [rel, edit] of Object.entries(edits)) {
    const p = join(dir, rel);
    if (edit === null) { rmSync(p, { recursive: true, force: true }); continue; }
    mkdirSync(dirname(p), { recursive: true });
    const old = (() => { try { return readFileSync(p, 'utf8'); } catch { return ''; } })();
    writeFileSync(p, typeof edit === 'function' ? edit(old) : edit);
  }
  return dir;
}

function check(edits) {
  const dir = tree(edits);
  try {
    return checkRepo(dir, JSON.parse(readFileSync(join(dir, 'docs-check.config.json'), 'utf8')));
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

function cli(edits) {
  const dir = tree(edits);
  try {
    return spawnSync(process.execPath, [CLI, '--root', dir, '--config', join(dir, 'docs-check.config.json')], { encoding: 'utf8' });
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

const replaceIn = (from, to) => (s) => {
  assert.ok(s.includes(from), `fixture lacks "${from}"`);
  return s.replace(from, to);
};
const has = (r, file, rule, text) =>
  assert.ok(r.errors.some((e) => e.file === file && e.rule === rule && (!text || e.message.includes(text))),
    `expected ${rule} on ${file}${text ? ` mentioning "${text}"` : ''}, got ${JSON.stringify(r.errors, null, 1)}`);
const none = (r, rule) =>
  assert.deepEqual(r.errors.filter((e) => !rule || e.rule === rule), [], 'unexpected findings');

const svgWith = (inner, open = '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10">') =>
  `${open}<rect width="10" height="10" fill="#fff"/>${inner}</svg>`;

test('valid fixture has no findings', () => {
  none(check());
});

test('exit code is 1 on findings and 0 when clean', () => {
  const clean = cli();
  assert.equal(clean.status, 0, clean.stdout + clean.stderr);
  assert.match(clean.stdout, /docs-check: 0 error\(s\)/);
  const failing = cli({ 'README.md': replaceIn('## Development', '## Hacking') });
  assert.equal(failing.status, 1);
  assert.match(failing.stdout, /^ERROR README\.md \[SECTIONS\]: .*Development/m);
  const usage = spawnSync(process.execPath, [CLI, '--root', join(VALID, 'nope')], { encoding: 'utf8' });
  assert.equal(usage.status, 2);
  const badArg = spawnSync(process.execPath, [CLI, '--frobnicate'], { encoding: 'utf8' });
  assert.equal(badArg.status, 2);
});

test('broken links are reported with file and rule', () => {
  const r = check({
    'README.md': (s) => s + '\nSee [missing](missing.md), [anchor only](#overview), [web](http://x.y) and [mail](mailto:a@b.c).\n',
    'specs/project.md': (s) => s + '\n![img](../nope.svg)\n',
    'comp-a/README.md': (s) => s + '\n[up](../specs/project.md#project) [bad](../nowhere/)\n',
  });
  has(r, 'README.md', 'LINKS', 'missing.md');
  has(r, 'specs/project.md', 'LINKS', '../nope.svg');
  has(r, 'comp-a/README.md', 'LINKS', '../nowhere/');
  assert.equal(r.errors.filter((e) => e.rule === 'LINKS').length, 3, JSON.stringify(r.errors));

  const run = cli({ 'README.md': (s) => s + '\n[gone](gone.md)\n' });
  assert.equal(run.status, 1);
  assert.match(run.stdout, /^ERROR README\.md \[LINKS\]: broken link: gone\.md$/m);
});

test('links inside code are not checked', () => {
  none(check({ 'README.md': (s) => s + '\n```\n[x](not-there.md)\n```\nand `[y](nor-this.md)`\n' }), 'LINKS');
});

test('missing root section is reported', () => {
  has(check({ 'README.md': replaceIn('## MCP clients', '## Clients') }), 'README.md', 'SECTIONS', 'MCP clients');
  // a heading with more words still matches, case-insensitively
  none(check({ 'README.md': replaceIn('## Quick start', '## quick start (Docker Compose)') }));
});

test('component not linked is reported', () => {
  has(check({ 'README.md': replaceIn('| [comp-a](comp-a/) | a component |\n', '') }), 'README.md', 'COMPONENT-LINKS', 'comp-a');
  // a link outside the Components section does not count
  has(check({ 'README.md': (s) => s.replace('| [comp-a](comp-a/) | a component |\n', '').replace('## Overview\n', '## Overview\n\n[comp-a](comp-a/)\n') }),
    'README.md', 'COMPONENT-LINKS', 'comp-a');
  // a module without cwd is checked by its name alone, with the message as before KS-0010
  const r = check({
    'specs/config.json': JSON.stringify({ modules: { 'comp-a': {} } }),
    'README.md': replaceIn('| [comp-a](comp-a/) | a component |\n', ''),
  });
  assert.deepEqual(r.errors.filter((e) => e.rule === 'COMPONENT-LINKS').map((e) => e.message),
    ['the Components section does not link comp-a/']);
});

// KS-0010: a module may live in another folder (`cwd`), e.g. docs-check in tools/docs-check.
const withTooling = (cwd, link) => ({
  'specs/config.json': JSON.stringify({ modules: { 'comp-a': { cwd: 'comp-a' }, tooling: { cwd } } }),
  'README.md': replaceIn('| [comp-a](comp-a/) | a component |\n',
    `| [comp-a](comp-a/) | a component |\n${link ? `| [tooling](${link}) | a tool |\n` : ''}`),
});

test('component linked by its cwd folder passes', () => {
  none(check(withTooling('tools/tooling', 'tools/tooling/')), 'COMPONENT-LINKS');
  none(check(withTooling('./tools/tooling/', 'tools/tooling/README.md')), 'COMPONENT-LINKS');
  // the module name still counts when the folder of that name is linked
  none(check(withTooling('tools/tooling', 'tooling/')), 'COMPONENT-LINKS');
});

test('component linked by neither name nor cwd is reported', () => {
  has(check(withTooling('tools/tooling', null)), 'README.md', 'COMPONENT-LINKS', 'tools/tooling/');
  has(check(withTooling('tools/tooling', 'tools/other/')), 'README.md', 'COMPONENT-LINKS', 'tooling/');
  // a cwd of the repository root or outside it does not stand in for a link
  has(check(withTooling('.', 'README.md')), 'README.md', 'COMPONENT-LINKS', 'tooling/');
  // a Windows drive path is not a repository folder either: the finding names only the module
  const drive = check(withTooling('C:/tools/tooling', null)).errors.filter((e) => e.rule === 'COMPONENT-LINKS');
  assert.deepEqual(drive.map((e) => e.message), ['the Components section does not link tooling/']);
});

test('too few SVGs is reported', () => {
  has(check({ 'README.md': replaceIn('<img src=".github/readme/two.svg" alt="flow">', '') }), 'README.md', 'SVG-COUNT');
  // a remote SVG does not count
  has(check({ 'README.md': replaceIn('.github/readme/two.svg', 'https://example.com/x.svg') }), 'README.md', 'SVG-COUNT');
});

test('missing component README or section is reported', () => {
  has(check({ 'comp-a/README.md': replaceIn('## Core features', '## Features') }), 'comp-a/README.md', 'SECTIONS', 'Core features');
  has(check({ 'comp-a/README.md': replaceIn('![arch](docs/images/arch.svg)', '') }), 'comp-a/README.md', 'SVG-COUNT');
  has(check({ 'comp-a/README.md': null }), 'comp-a/README.md', 'MISSING');
});

test('svg rules', () => {
  const svg = (content) => check({ '.github/readme/two.svg': content });
  const rule = (content, text) => has(svg(content), '.github/readme/two.svg', 'SVG-RULES', text);
  rule(svgWith('<foreignObject><div/></foreignObject>'), 'foreignObject');
  rule(svgWith('<rect width="1" height="1" onclick="alert(1)"/>'), 'event-handler');
  rule(svgWith('<a href="https://evil.example/">x</a>'), 'href');
  rule(svgWith('<use xlink:href="other.svg#x"/>'), 'href');
  rule(svgWith('<image href="data:image/png;base64,AAAA"/>'), 'image');
  rule(svgWith('', '<svg xmlns="http://www.w3.org/2000/svg" width="10">'), 'viewBox');
  rule(svgWith('<g><text>unclosed</g>'), 'well-formed');
  rule('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="10" height="10" fill="#fff"/>', 'well-formed');
  rule('<html><svg viewBox="0 0 1 1"/></html>', 'root');
  rule('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><g><text>x</text></g></svg>', 'background');
  rule('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="10" height="10" fill="none"/></svg>', 'background');
  rule('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="5" height="10" fill="#fff"/></svg>', 'background');
  // passing: a dark-mode media query instead of a background, and a percentage background
  none(svg('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><style>text{fill:#000} @media (prefers-color-scheme: dark) { text { fill: #fff } }</style><text>x</text></svg>'));
  none(svg('<?xml version="1.0"?>\n<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><rect width="100%" height="100%" fill="#0B1220"/><![CDATA[ <not a tag> ]]></svg>'));
});

test('svg with script is reported', () => {
  const r = check({ 'comp-a/docs/images/arch.svg': svgWith('<script>alert(1)</script>') });
  has(r, 'comp-a/docs/images/arch.svg', 'SVG-RULES', 'script');
  const run = cli({ 'comp-a/docs/images/arch.svg': svgWith('<script>alert(1)</script>') });
  assert.equal(run.status, 1);
  assert.match(run.stdout, /^ERROR comp-a\/docs\/images\/arch\.svg \[SVG-RULES\]: contains <script>$/m);
});

test('missing section is reported', () => {
  const run = cli({ 'comp-a/README.md': replaceIn('## Run', '## Running it') });
  // the match is a prefix, so "Running it" satisfies "Run"
  assert.equal(run.status, 0, run.stdout);
  const failing = cli({ 'comp-a/README.md': replaceIn('## Run', '## Start') });
  assert.equal(failing.status, 1);
  assert.match(failing.stdout, /^ERROR comp-a\/README\.md \[SECTIONS\]: missing section "## Run"$/m);
});

test('retired terms are reported', () => {
  has(check({ 'README.md': (s) => s + '\nThe old-tool-name is gone.\n' }), 'README.md', 'RETIRED', 'old-tool-name');
  has(check({ 'scripts/smoke.ps1': (s) => s + '# Migrated from elsewhere\n' }), 'scripts/smoke.ps1', 'RETIRED', 'migrated from');
  has(check({ 'docker-compose.yml': (s) => s + '# old-tool-name\n' }), 'docker-compose.yml', 'RETIRED', 'old-tool-name');
  // word-bounded: a longer identifier is not the term
  none(check({ 'README.md': (s) => s + '\nold-tool-names-are-fine\n' }), 'RETIRED');
  // files outside liveDocs are not searched
  none(check({ 'notes/history.md': 'old-tool-name\n' }), 'RETIRED');
});

test('tool list must match @Tool names', () => {
  has(check({ 'comp-a/README.md': replaceIn('| `beta` | the second tool |\n', '') }), 'comp-a/README.md', 'TOOLS', 'beta');
  has(check({ 'comp-a/README.md': replaceIn('| `beta` | the second tool |\n', '| `beta` | the second tool |\n| `gamma(x)` | not a tool |\n') }),
    'comp-a/README.md', 'TOOLS', 'gamma');
  has(check({ 'comp-a/src/main/java/demo/More.java': 'class More { @Tool(name = "delta") void d() {} }\n' }), 'comp-a/README.md', 'TOOLS', 'delta');
  has(check({ 'comp-a/README.md': replaceIn('### MCP tools', '### Tools') }), 'comp-a/README.md', 'TOOLS', 'MCP tools');
  // a table in a later section does not count as the tool list
  has(check({ 'comp-a/README.md': (s) => s.replace('| `beta` | the second tool |\n', '') + '\n## Extra\n\n| x | y |\n|---|---|\n| `beta` | elsewhere |\n' }),
    'comp-a/README.md', 'TOOLS', 'beta');
});

test('port must match source', () => {
  has(check({ 'comp-a/README.md': replaceIn('`8091`', '`8090`') }), 'comp-a/README.md', 'PORT', '8091');
  has(check({ 'comp-a/src/main/resources/application.yml': replaceIn('port: 8091', 'port: 9000') }), 'comp-a/README.md', 'PORT', '9000');
  has(check({ 'README.md': replaceIn('http://localhost:8097', 'http://localhost:8080') }), 'README.md', 'PORT', '8097');
  has(check({ 'docker-compose.yml': replaceIn('SERVER_PORT:-8091', 'SERVER_PORT:-9091') }), 'README.md', 'PORT', '9091');
  has(check({ 'comp-a/README.md': replaceIn('| HTTP port | `8091` |\n', '') }), 'comp-a/README.md', 'PORT', 'no match');
  has(check({ 'docker-compose.yml': null }), 'README.md', 'PORT', 'docker-compose.yml');
});

test('license text must equal the MIT text', () => {
  // line endings and trailing whitespace do not matter
  none(check({ LICENSE: (s) => s.replace(/\n/g, '  \r\n') }));
  has(check({ LICENSE: replaceIn('free of charge', 'for a fee') }), 'LICENSE', 'LICENSE', 'line 5');
  has(check({ LICENSE: replaceIn('Fixture Holder', 'Someone Else') }), 'LICENSE', 'LICENSE', 'line 3');
  has(check({ LICENSE: (s) => s + '\nExtra terms apply.\n' }), 'LICENSE', 'LICENSE', 'differs');
  has(check({ LICENSE: null }), 'LICENSE', 'LICENSE', 'does not exist');
});

test('license section must link LICENSE', () => {
  has(check({ 'README.md': replaceIn('## License', '## Licence terms') }), 'README.md', 'SECTIONS', 'License');
  has(check({ 'README.md': replaceIn('[MIT](LICENSE)', 'MIT') }), 'README.md', 'SECTIONS', 'does not link LICENSE');
  // a link to LICENSE elsewhere in the README does not count
  has(check({ 'README.md': (s) => s.replace('[MIT](LICENSE)', 'MIT').replace('## Overview\n', '## Overview\n\n[licence](LICENSE)\n') }),
    'README.md', 'SECTIONS', 'does not link LICENSE');
});

test('missing or changed LICENSE fails the CLI', () => {
  const missing = cli({ LICENSE: null });
  assert.equal(missing.status, 1);
  assert.match(missing.stdout, /^ERROR LICENSE \[LICENSE\]: LICENSE does not exist$/m);
  assert.match(missing.stdout, /^ERROR README\.md \[LINKS\]: broken link: LICENSE$/m);
  const changed = cli({ LICENSE: replaceIn('MERCHANTABILITY', 'MERCHANTABILITY OR TITLE') });
  assert.equal(changed.status, 1);
  assert.match(changed.stdout, /^ERROR LICENSE \[LICENSE\]: LICENSE differs from the MIT text at line \d+/m);
  const noSection = cli({ 'README.md': (s) => s.replace(/\n## License\n[\s\S]*$/, '\n') });
  assert.equal(noSection.status, 1);
  assert.match(noSection.stdout, /^ERROR README\.md \[SECTIONS\]: missing section "## License"$/m);
});

test('a license spdx other than MIT is a configuration error', () => {
  const dir = tree({ 'docs-check.config.json': (s) => s.replace('"spdx": "MIT"', '"spdx": "GPL-3.0"') });
  try {
    const run = spawnSync(process.execPath, [CLI, '--root', dir, '--config', join(dir, 'docs-check.config.json')], { encoding: 'utf8' });
    assert.equal(run.status, 2, run.stdout + run.stderr);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});

test('a sectionLinks entry not listed in sections still requires the section', () => {
  const r = check({
    'docs-check.config.json': (s) => s.replace('"Development", "License"]', '"Development"]'),
    'README.md': (s) => s.replace(/\n## License\n[\s\S]*$/, '\n'),
  });
  has(r, 'README.md', 'SECTIONS', 'missing section "## License"');
});
