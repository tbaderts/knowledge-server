# Verification — KS-0010: Run the docs check in spec verify

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Docs-check tests pin the `docs-check` module and the `impacts` entries; removals are reported | `tools/docs-check/test/repo.test.mjs` "spec verify runs docs-check" passes against the real `specs/config.json`, as edited by the human; it failed before the edit (T-1). "each missing piece of the docs-check wiring is reported" passes: five removals (module, `cwd`, a verify command, kb-server and kb-explorer `impacts`) each give their message. Both ran in `evidence/docs-check-2.log` (28 pass, 0 fail) | PASS |
| AC-2 | `spec verify KS-0010` records the docs-check commands with exit 0 | `evidence/last-run.json` (ranAt 2026-12-11T18:58:44Z): `result: pass`; `modules: kb-server, docs-check`; commands `./gradlew check` (kb-server, 0), `node docs-check.mjs --root ../..` (docs-check, 0), `npm test` (docs-check, 0). `spec status` shows "verified with kb-server, docs-check" | PASS |
| AC-3 | A documentation error fails `spec verify` | `docs-failure-run.log`: with a broken link appended to `kb-server/README.md`, `node docs-check.mjs` exited 1 (`ERROR kb-server/README.md [LINKS]: broken link: does-not-exist-ks0010.md`). `npm test` also exited 1, through the repository test. The run printed `verify: FAIL` and exited 1, with `result: fail` in the evidence. The README was restored from a copy, and the green run is AC-2's | PASS |
| AC-4 | `COMPONENT-LINKS` accepts the module's `cwd` folder | `tools/docs-check/test/docs-check.test.mjs`: "component linked by its cwd folder passes" (`tools/tooling/`, `./tools/tooling/` normalised, and the name folder) and "component linked by neither name nor cwd is reported" (the finding names both folders; a `cwd` of `.` does not count). Both failed before T-2. "component not linked is reported" still passes, and now also checks a module without `cwd`: it gets exactly the old message, "the Components section does not link comp-a/". A Windows drive `cwd` does not count as a folder. The real root README passes with the new module (docs-check 0 errors) | PASS |
| AC-5 | Docs say `spec verify` runs the check; all suites pass | `specs/project.md` Documentation bullet, root `README.md` Development "Documentation check" bullet, and the `tools/docs-check/README.md` Usage paragraph and `COMPONENT-LINKS` row. docs-check: 0 errors. kb-server `./gradlew check`: 232 tests, 0 failures. docs-check tests: 28/28. kb-explorer `npm test`: 76 + 31 pass | PASS |

## Goal Assessment

Met. The Goal was to make `spec verify` run the documentation check and its tests, so that they
are part of the recorded evidence, using `specs/config.json` as edited by a human.
- `spec verify` now runs both commands for every kb-server or kb-explorer ticket, and records them
  in `evidence/last-run.json` (AC-2).
- A documentation error fails the run (AC-3).
- The docs-check tests guard the wiring against removal (AC-1).
- The docs-check rule that the new module would have broken was adapted first (AC-4).

Deferred, as stated in the proposal: root README edits made after `spec verify` do not make the
evidence stale. Fixing that needs a spec-engine change.

## Policy Review

<!-- For each policy: PASS, N/A (with reason) or EXCEPTION (only if the design declared it).
     Answer the policy's review questions against the actual diff
     (`git diff $(git merge-base main HEAD)`), not against the design. -->

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | N/A | No kb-server code change. |
| P-02 | Knowledge repositories are read-only and confined | N/A | No repository access changes. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | No MCP tool, resource or REST change. |
| P-04 | Retrieval changes are measured | N/A | No retrieval change. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | The fixture and configuration tests were written first and failed for the stated reasons (T-1, tasks.md Notes). AC-2 and AC-3 are proven by real `spec verify` runs. |
| P-06 | Simplicity and dependencies | PASS | No new dependency; reuses `impacts` and the existing npm script. |
| P-07 | Observability and errors | N/A | No runtime change. |
| P-08 | Documentation follows behaviour | PASS | `spec verify` now enforces P-08. The three documents are updated; docs-check 0 errors. |

## Independent Review

The spec-reviewer agent judged the goal met and every AC proven, with one major finding and five
minor ones:
1. **[major] `spec ci` now exits 1.** Every unarchived done ticket (KS-0001 to KS-0009, confirmed
   with `spec ci`) has evidence recorded without `docs-check`. After the `impacts` edit, its verify
   gate fails with "evidence does not cover module(s) docs-check". The design covered only future
   tickets. **Recorded, not fixed here:** the fix is to archive those tickets (`spec archive`;
   archived tickets take no part in `spec ci`) or re-verify them. That acts on other tickets, one
   of them another session's (KS-0011), so it is the requester's decision. It is added to design.md
   (Risks) and listed under Follow-ups. KS-0010's own gate and evidence are not affected.
2. **[minor] `checkRepo`'s JSDoc ended up above `moduleFolders`.** Fixed: moved back.
3. **[minor] The "module without `cwd`" path was argued, not tested.** Fixed: "component not
   linked is reported" now checks `{ "comp-a": {} }` and pins the exact old message.
4. **[minor] Windows drive paths (`C:/x`) were accepted as a `cwd` folder.** Fixed: they are
   rejected, with a test.
5. **[minor] `specs/config.json` has no newline at the end** (from the human edit). Left to the
   requester; agents may not edit the file.
6. **[minor] The fingerprint gap** (root README edits after `spec verify` do not stale the
   evidence). Already deferred in the proposal. It matters while KS-0011 edits the root README in
   the same tree; docs-check still reports 0 errors.

After the fixes: `spec verify` (18:58:44Z) PASS. kb-server 232 tests; docs-check both commands
exit 0, 28 tests.

## Automated Evidence

`evidence/last-run.json`, ranAt 2026-12-11T18:58:44Z, from `spec verify` after `./gradlew cleanTest`:
- Policy check: PASS.
- kb-server `./gradlew check`: exit 0, 232 tests.
- docs-check `node docs-check.mjs --root ../..`: exit 0.
- docs-check `npm test`: exit 0, 28 tests.

Also run:
- `docs-failure-run.log`: the injected-failure run (AC-3).
- kb-explorer `npm test` by hand: 76 + 31 pass.

## Follow-ups

- **Requester:** archive the done tickets (KS-0001 to KS-0009, and KS-0011 when it is finished),
  or re-run `spec verify` on them, so that `spec ci` passes again (review finding 1).
- Optional spec-engine change: fingerprint a docs module over the files it checks, such as the
  root README (deferred in the proposal).
- Optional: add the trailing newline to `specs/config.json`.

## Verdict

Verdict: GOAL MET
