// Checks on the real repository (KS-0005): the documentation rules hold, the folded architecture
// document is gone, and CI runs docs-check.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { checkRepo } from '../docs-check.mjs';

const REPO = fileURLToPath(new URL('../../../', import.meta.url));
const CONFIG = JSON.parse(readFileSync(fileURLToPath(new URL('../docs-check.config.json', import.meta.url)), 'utf8'));
const at = (rel) => join(REPO, rel);

test('the repository passes docs-check', () => {
  const { errors } = checkRepo(REPO, CONFIG);
  assert.deepEqual(errors.map((e) => `${e.file} [${e.rule}]: ${e.message}`), []);
});

test('ARCHITECTURE.md is gone', () => {
  assert.equal(existsSync(at('kb-server/docs/ARCHITECTURE.md')), false, 'kb-server/docs/ARCHITECTURE.md still exists');
  assert.ok(CONFIG.retiredTerms.includes('ARCHITECTURE.md'), 'live documents are not searched for links to it');
});

test('CI workflow runs docs-check', () => {
  const file = at('.github/workflows/docs.yml');
  assert.ok(existsSync(file), '.github/workflows/docs.yml is missing');
  const wf = readFileSync(file, 'utf8').replace(/\r\n/g, '\n');
  const on = wf.match(/^on:\n((?:[ \t]+.*\n)+)/m)?.[1] ?? '';
  assert.match(on, /^\s+push:/m, 'the workflow does not run on push');
  assert.match(on, /^\s+pull_request:/m, 'the workflow does not run on pull requests');
  assert.match(wf, /^\s+- run: node tools\/docs-check\/docs-check\.mjs\s*$/m, 'no step runs docs-check');
  assert.match(wf, /^\s+- run: npm --prefix tools\/docs-check test\s*$/m, 'no step runs the docs-check tests');
  assert.doesNotMatch(wf, /continue-on-error:\s*true/, 'a failure would not fail the job');
});

// KS-0010: `spec verify` runs docs-check as module docs-check, which kb-server and kb-explorer list in
// `impacts`. specs/config.json is edited by a human; this pins the result.
const DOCS_CHECK = { cwd: 'tools/docs-check', verify: ['node docs-check.mjs --root ../..', 'npm test'] };

function specConfigProblems(cfg) {
  const problems = [];
  const mod = cfg.modules?.['docs-check'];
  if (!mod) problems.push('no docs-check module');
  else {
    if (mod.cwd !== DOCS_CHECK.cwd) problems.push(`docs-check cwd is ${JSON.stringify(mod.cwd)}`);
    if (JSON.stringify(mod.verify) !== JSON.stringify(DOCS_CHECK.verify)) problems.push(`docs-check verify is ${JSON.stringify(mod.verify)}`);
  }
  for (const m of ['kb-server', 'kb-explorer']) {
    if (!(cfg.modules?.[m]?.impacts ?? []).includes('docs-check')) problems.push(`${m} does not list docs-check in impacts`);
  }
  return problems;
}

test('spec verify runs docs-check', () => {
  assert.deepEqual(specConfigProblems(JSON.parse(readFileSync(at('specs/config.json'), 'utf8'))), []);
});

test('each missing piece of the docs-check wiring is reported', () => {
  const expected = () => ({ modules: {
    'kb-server': { cwd: 'kb-server', verify: ['./gradlew check'], impacts: ['docs-check'] },
    'kb-explorer': { cwd: 'kb-explorer', verify: ['npm test'], impacts: ['docs-check'] },
    'docs-check': structuredClone(DOCS_CHECK),
  } });
  assert.deepEqual(specConfigProblems(expected()), []);
  const cases = [
    [(c) => delete c.modules['docs-check'], 'no docs-check module'],
    [(c) => { c.modules['docs-check'].cwd = '.'; }, 'docs-check cwd'],
    [(c) => { c.modules['docs-check'].verify.pop(); }, 'docs-check verify'],
    [(c) => delete c.modules['kb-server'].impacts, 'kb-server does not list'],
    [(c) => { c.modules['kb-explorer'].impacts = []; }, 'kb-explorer does not list'],
  ];
  for (const [breakIt, message] of cases) {
    const cfg = expected();
    breakIt(cfg);
    assert.ok(specConfigProblems(cfg).some((p) => p.startsWith(message)), `not reported: ${message}`);
  }
});

test('package.json files declare MIT', () => {
  for (const f of ['kb-explorer/package.json', 'tools/docs-check/package.json']) {
    const pkg = JSON.parse(readFileSync(at(f), 'utf8'));
    assert.equal(pkg.license, 'MIT', `${f} has license ${JSON.stringify(pkg.license)}`);
  }
});

test('the licence rule stays configured', () => {
  assert.deepEqual(CONFIG.license, { file: 'LICENSE', spdx: 'MIT', copyright: 'Copyright (c) 2026 Toni Badertscher' });
  assert.equal(CONFIG.root.sectionLinks?.License, 'LICENSE');
  assert.ok(CONFIG.root.sections.includes('License'));
});
