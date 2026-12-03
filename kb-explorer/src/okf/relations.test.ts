import { test } from 'node:test';
import assert from 'node:assert/strict';
import { groupByRelation, relationLabel } from './relations.ts';

const out = (relation: string, target: string | null, title: string | null = null, targetText = 'x') => ({
  relation,
  target,
  title,
  targetText,
});

test('groupByRelation: one group per relation name, in order of first appearance, entries in declared order', () => {
  const groups = groupByRelation([
    out('depends on', 'r/a.md'),
    out('constrains', 'r/c.md'),
    out('depends on', 'r/b.md'),
  ]);
  assert.deepEqual(groups.map((g) => g.relation), ['depends on', 'constrains']);
  assert.deepEqual(groups[0].entries.map((e) => e.target), ['r/a.md', 'r/b.md']);
  assert.deepEqual(groups[1].entries.map((e) => e.target), ['r/c.md']);
});

test('groupByRelation: nothing in, nothing out', () => {
  assert.deepEqual(groupByRelation([]), []);
});

test('relationLabel: the title, else the file name, else the text that matched nothing', () => {
  assert.equal(relationLabel({ path: 'r/concepts/a.md', title: 'Alpha' }), 'Alpha');
  assert.equal(relationLabel({ path: 'r/concepts/a.md', title: null }), 'a.md');
  assert.equal(relationLabel({ path: null, title: null, text: 'no-such-thing' }), 'no-such-thing');
});
