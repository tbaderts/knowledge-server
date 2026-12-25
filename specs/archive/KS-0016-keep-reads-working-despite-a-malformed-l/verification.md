# Verification — KS-0016: Keep reads working despite a malformed link

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

All tests named here ran and passed in the latest `spec verify`. The tests for AC-1 to AC-6 failed
before the change.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Other documents are read with links and "Cited by" | `MalformedLinkTest#otherDocumentsAreReadWithTheirLinks` (evidence/kb-server-1.log) | PASS |
| AC-2 | The malformed link is listed as `100%.md`, broken | `MalformedLinkTest#theMalformedLinkIsListedAsBroken` (evidence/kb-server-1.log) | PASS |
| AC-3 | REST: 200 for every document, `exists: false` for the malformed link | `MalformedLinkTest#restReturnsTheLinksOfEveryDocument` (evidence/kb-server-1.log) | PASS |
| AC-4 | Every kind of malformed escape is broken, none is an error | `ConceptLinksTest#malformedTargetsAreBrokenAsWritten`, `#aMalformedTargetIsNotMistakenForAPathWithTheSameText` (evidence/kb-server-1.log) | PASS |
| AC-5 | `+` is a plus sign | `ConceptLinksTest#aPlusSignIsAPlusSign` (evidence/kb-server-1.log) | PASS |
| AC-6 | A failing document is left out with one warning | `ConceptLinksTest#aFailingDocumentIsLeftOutWithOneWarning` (evidence/kb-server-1.log) | PASS |
| AC-7 | Existing behaviour unchanged | `./gradlew check`: 307 tests, 0 failed, 1 skipped (needs a file system that ignores case); no existing test changed (evidence/kb-server-1.log) | PASS |

## Goal Assessment

Met. One malformed link no longer affects reading any document, over MCP or REST, and it is shown to
the reader so that it can be corrected. The reviewer sent 20,000 random link targets through the new
code before T-7 without an exception; the old code failed on 4,899 of them.

Chat has no test of its own for this. It uses the same code as `readKnowledgeBase`.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Test data is neutral; `RepositoryNeutralityTest` passes. |
| P-02 | Knowledge repositories are read-only and confined | PASS | Reads only; existence is checked through the confined `fileExists`. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | No tool, parameter, field or status changes. |
| P-04 | Retrieval changes are measured | N/A | Links are not part of the index. The eval ran anyway: recall@5 1.000, MRR 0.885, as before. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Tests written first and seen to fail, including the one added in T-7. |
| P-06 | Simplicity and dependencies | PASS | One class; the decoder comes from Spring; no dependency. |
| P-07 | Observability and errors | PASS | One WARN with the document and the exception; malformed targets at DEBUG. |
| P-08 | Documentation follows behaviour | PASS | kb-server README and the class comment describe the behaviour. |

## Independent Review

The spec-reviewer agent's verdict was MET, with four minor findings. The fixes (T-7) are covered by
tests but were not reviewed again.

| Finding | Severity | Resolution |
|---|---|---|
| A malformed text can equal the path of a real file, giving a false citation or hiding a valid link | minor | fixed, with a test |
| An escaped U+FFFD in a file name counts as invalid UTF-8 | minor | accepted; comment and design corrected |
| Comments claimed that other link checkers treat malformed targets the same way | minor | fixed: class comment and design corrected |
| README: "left out of the links and cited by lists" was too broad | minor | fixed |

## Automated Evidence

`evidence/last-run.json`: PASS. Policy check: no errors.

| Module | Command | Exit code |
|---|---|---|
| kb-server | `./gradlew check` | 0 |
| docs-check | `node docs-check.mjs --root ../..` | 0 |
| docs-check | `npm test` | 0 |

## Follow-ups

- kb-explorer's document view opens a link `100%.md` if a file with that name exists, while the Links
  panel shows it as broken. Rare; no ticket proposed.

## Verdict

Verdict: GOAL MET
