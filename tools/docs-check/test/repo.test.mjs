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
