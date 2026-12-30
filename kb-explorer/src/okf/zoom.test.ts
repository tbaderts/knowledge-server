import { test } from 'node:test';
import assert from 'node:assert/strict';
import { FIT, MAX_SCALE, MIN_SCALE, zoomAt } from './zoom.ts';

test('zooming keeps the point under the cursor in place', () => {
  const view = { scale: 2, x: -30, y: 12 };
  const next = zoomAt(view, 3, 400, 250);
  assert.equal(next.scale, 3);
  // the same point of the diagram is at (400, 250) before and after
  assert.ok(Math.abs((400 - next.x) / 3 - (400 - view.x) / 2) < 1e-9);
  assert.ok(Math.abs((250 - next.y) / 3 - (250 - view.y) / 2) < 1e-9);
});

test('zooming there and back gives the same view', () => {
  assert.deepEqual(zoomAt(zoomAt(FIT, 2, 100, 50), 1, 100, 50), FIT);
});

test('the scale stays between 20 % and 1000 %, and the view does not move at a limit', () => {
  assert.equal(MIN_SCALE, 0.2);
  assert.equal(MAX_SCALE, 10);
  assert.equal(zoomAt(FIT, 0.01, 0, 0).scale, 0.2);
  const largest = zoomAt(FIT, 50, 100, 100);
  assert.equal(largest.scale, 10);
  assert.deepEqual(zoomAt(largest, 20, 7, 7), largest);
});
