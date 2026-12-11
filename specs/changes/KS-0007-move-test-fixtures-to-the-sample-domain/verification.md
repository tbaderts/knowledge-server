# Verification — KS-0007: Move test fixtures to the sample domain

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | No trading identifiers or foreign ticket ids in the scanned files | `io.kbserver.RepositoryNeutralityTest#noOmsReferencesInRepository` passed in the `spec verify` of 2026-12-11T13:56Z (evidence/kb-server-1.log; JUnit XML in `kb-server/build/test-results/test`). The scan skips `specs/`, `.env`, build output, the docs-check config and, per the amended AC-1, only `.claude/skills/spec-*/SKILL.md` | PASS |
| AC-2 | The matcher flags each identifier and none of the legitimate samples | `io.kbserver.RepositoryNeutralityTest#vocabularyCheckFlagsTradingTermsOnly` passed (same run). It asserts all AC-1 identifiers, including `SPEC-0086` and `spec-0086`, and the seven negative samples plus `a filled form` and `The order of the steps`. The scan and the test share `findings()` | PASS |
| AC-3 | Both suites pass with no fewer tests | kb-server `./gradlew check` exit 0, **226** tests (baseline 225 + 1 new), 0 failures. Per class against the baseline: DocumentRepositoryTest 25/25, FrontMatterTest 5/5, MarkdownAnchorsTest 2/2, OkfMetadataTest 11/11, SectionChunkerTest 8/8, KnowledgeIndexServiceTest 13/13, KnowledgeBaseToolsTest 49/49, RepositoryNeutralityTest 2 (was 1). All 39 classes were compared, and no other class changed. kb-explorer `npm test` exit 0: **76** node:test and **31** Vitest (baseline 76 + 31), evidence/kb-explorer-1.log | PASS |
| AC-4 | Every assertion kept; only domain words and derived values changed | Diff review (T-8). For each of the 17 changed fixture test files, lines removed = lines added, and the assertion-line count before = after (e.g. KnowledgeBaseToolsTest 169/169, App.test.tsx 87/87, DocumentRepositoryTest 63/63). The independent reviewer read every diff and confirmed that no assertion was removed, loosened or made vacuous, and that the ranking, sort-order and noneMatch checks keep their meaning | PASS |

## Goal Assessment

Met. The Goal asked for the fixtures of both modules to move to the lending-library domain without
weakening the tests, and for the foreign ticket id to leave `cockpit.yaml`.
- All the files named in the Goal changed, plus the further files the scan found: `links.test.ts`,
  `styleRules.test.ts`, `header`, `search`, `searchSession`, `sidebar`, `api`, `frontMatter`,
  `KnowledgeIndexServiceTest`, `KnowledgeBaseToolsTest` and `MarkdownAnchorsTest`.
- Trading names that the guard does not flag were moved too: `order-acceptance`, `OrderCreateCmd`,
  the tag `fix` and `WORKING`.
- `cockpit.yaml` line 1 no longer cites SPEC-0086.
- A regression guard now keeps the identifiers out.

Left out on purpose:
- generic OKF vocabulary, and plain English "order";
- `specs/` and the shared spec-engine skills, which are historical or installed unchanged.

## Policy Review

<!-- For each policy: PASS, N/A (with reason) or EXCEPTION (only if the design declared it).
     Answer the policy's review questions against the actual diff
     (`git diff $(git merge-base main HEAD)`), not against the design. -->

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | The goal of the ticket. `RepositoryNeutralityTest` now also forbids trading identifiers, and the fixtures use the domain of `examples/sample-knowledge`. |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path-taking entry point changed. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | No tool, resource or REST change. Production code changed only in two comments (`SectionChunk.java` Javadoc, `links.ts`). |
| P-04 | Retrieval changes are measured | N/A | No retrieval change. The ranking tests keep their outcomes with equivalent fixtures, and `RetrievalEvalTest` 3/3 passes unchanged. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | T-1 wrote the check first. The scan failed and listed the fixtures, then passed after T-2 to T-6. Both behaviours of the check are unit-tested. |
| P-06 | Simplicity and dependencies | PASS | No dependency. Only words changed, plus one test method. |
| P-07 | Observability and errors | N/A | No runtime behaviour changed. |
| P-08 | Documentation follows behaviour | PASS | `specs/project.md` (Tests) and `kb-server/README.md` (Testing) describe the new check. docs-check: 0 errors. |

## Independent Review

The spec-reviewer agent reran the tests itself and read every diff. Its verdict: goal met, with
five minor findings.
1. **`SKIPPED_DIRS` in `RepositoryNeutralityTest` also gains `.venv`, `__pycache__`,
   `.pytest_cache` and `mlruns`.** Not KS-0007's: KS-0011, run by another session in the same
   working tree, made this edit (its design.md says so). Left in place, because it is not this
   ticket's to revert. **When committing, split that hunk out** of KS-0007's commit (for example
   with `git add -p`), so it goes in with KS-0011.
2. **`SPEC-\d{4}` was matched case-sensitively; AC-1 asks for case-insensitive.** Fixed: the
   pattern is now `(?i:\bSPEC-\d{4}\b)`, and the unit test also asserts `spec-0086`.
3. **`kb-server/README.md` did not describe the new rule (P-08).** Fixed: the Testing paragraph now
   mentions the fixture vocabulary.
4. **The skills exclusion matched any file under `.claude/skills/spec-*`, not only `SKILL.md`.**
   Fixed: `isSpecEngineSkill` accepts only `.claude/skills/spec-<name>/SKILL.md`.
5. **verification.md was still the template.** Fixed: this document.

`spec verify` and docs-check were rerun after fixes 2 to 4 (below).

## Automated Evidence

`evidence/last-run.json`, ranAt 2026-12-11T13:56:12Z, after `./gradlew cleanTest`, so the tests
really ran.
- Policy check (changes since main, merge-base cf82916): PASS.
- kb-server `gradlew check`: exit 0. JUnit XML: 226 tests, 0 failures, 0 errors.
- kb-explorer `npm test`: exit 0, 76 node:test and 31 Vitest.
- `node tools/docs-check/docs-check.mjs`: 0 errors. It is not part of `spec verify`; KS-0010 tracks
  that.

## Follow-ups

- None new. When committing, keep KS-0011's `SKIPPED_DIRS` hunk and its other files (and KS-0006's
  uncommitted licence work) out of KS-0007's commit.

## Verdict

Verdict: GOAL MET
