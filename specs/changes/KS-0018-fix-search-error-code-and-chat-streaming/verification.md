# Verification — KS-0018: Fix search, error code and chat streaming bugs

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | A shorter list is the top of a longer one | `TopKRankingTest#aShorterListIsTheTopOfALongerOne`, three modes (evidence/kb-server-1.log). The hybrid case failed with the old pool; keyword and semantic passed with it too, so they only guard | PASS |
| AC-2 | Eval floors pass, no metric lower | `RetrievalEvalTest#recallAt5AndMrrMeetBaseline`: recall@5 1.000, MRR 0.885 before and after, floors untouched | PASS |
| AC-3 | 404 Problem+JSON for a missing or outside document | `KnowledgeApiControllerTest#missingDocumentIs404ProblemJson` (6 paths, both endpoints), `#documentOutsideTheRepositoryIs404` (a real document next to the repository) | PASS |
| AC-4 | 400 Problem+JSON for `topK` below 1 | `KnowledgeApiControllerTest#topKBelowOneIs400ProblemJson`, `#topKOfOneReturnsAtMostOneHit` (no embeddings there, so semantic gives 0 hits) | PASS |
| AC-5 | A 404 is requested once, a 500 is retried | `App.queries.test.tsx`, both tests (evidence/kb-explorer-1.log) | PASS |
| AC-6 | The header names sections and documents | `App.test.tsx` "the results header counts sections and documents", `search.test.ts` "resultCount names…" | PASS |
| AC-7 | Text reaches the client while the model writes | `ChatStreamingAnthropicTest#textReachesTheClientWhileTheModelStillWrites`; it fails when the text is buffered in `KnowledgeChatService` on purpose | PASS |

## Goal Assessment

Items 1 to 3 of the Goal are met. **Item 4 is not met literally:** with `claude-sonnet-5-5`, the model
named in the Goal, an answer after a tool call still arrives in one piece. The Goal suspected the client
library; measurements showed that the Anthropic API itself sends it that way for this model, and no
request setting that was tried changes it. The requester approved the proposal, which says so and limits
item 4 to a regression test and documentation. `claude-haiku-5-5`, the default, streams.

Measured on 2026-12-30 with real embeddings (`baai/bge-m3`, 285 documents, 52 golden queries of the oms
repository), old and new server over the same pages:

| Mode, topK | Before: recall@5 / MRR | After: recall@5 / MRR |
|---|---|---|
| keyword, 20 | 1.000 / 0.897 | 1.000 / 0.897 |
| semantic, 20 | 0.962 / 0.797 | 0.962 / 0.797 |
| hybrid, 20 | 1.000 / 0.899 | 1.000 / 0.899 |
| hybrid, 5 | 0.962 / 0.888 | 0.981 / 0.894 |

The page of the Goal's example query ranks 3rd with `topK` 5, 20 and 50 (before: absent with 5). These
numbers were taken before the pool for lists above 50 results was changed (F-1); for the `topK` values
measured, the pool is the same 200.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | `RepositoryNeutralityTest`; test texts are neutral |
| P-02 | Knowledge repositories are read-only and confined | PASS | New confinement test at the REST level; `RepositoryConfinementTest` passes |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | Success answers unchanged; `topK=0` now 400, as the proposal says |
| P-04 | Retrieval changes are measured | PASS | Before and after above; floors not touched |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Each new behaviour test was seen failing first; AC-7 guards existing behaviour |
| P-06 | Simplicity and dependencies | PASS | No new dependency |
| P-07 | Observability and errors | PASS | Problem+JSON through one helper; SLF4J |
| P-08 | Documentation follows behaviour | PASS | Both module READMEs and `.env.example`; docs-check passes |

## Reviews

| Review | Ran | Findings |
|---|---|---|
| code-review | yes | 3 |
| security-review | n/a: not required, no security-relevant path is changed | 0 |
| acceptance-review | yes | 4 |

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | Long lists come back too short, because chunks of a section are merged after the pool is cut | fixed | Pool of four chunks per result above 50; `TopKRankingTest#aLongListIsFilledAlthoughChunksOfASectionAreMerged` got 67 of 200 before |
| F-2 | code-review | The README says the order never changes, but above the pool size it can | fixed | README limits the statement to `topK` up to 50 |
| F-3 | code-review | A huge `topK` could exhaust the memory | rejected | `TopKRankingTest#aHugeTopKReturnsWhatThereIs` passed before any fix with the largest integer. The pool is now limited to the index size anyway |
| F-4 | acceptance-review | The escaping-path cases would give 404 even without confinement | fixed | `#documentOutsideTheRepositoryIs404` uses a real document outside |
| F-5 | acceptance-review | README: "Errors have a Problem+JSON body" is broader than the code | fixed | Limited to the listed cases |
| F-6 | acceptance-review | A Javadoc comment in `AnthropicStub` sat above the wrong method | fixed | Moved back |
| F-7 | acceptance-review | From `topK` 21 up the pool is smaller than before, so a list of many long sections can be shorter than asked | fixed | Accepted and documented in the README; kb-explorer and MCP ask for at most 20 |

## Automated Evidence

`evidence/last-run.json`, 2026-12-30 08:07 UTC, result pass, policy check without errors:

- kb-server `./gradlew check`: exit 0; 403 tests, 0 failures, 1 skipped (`ConceptRelationsTest`, not
  part of this ticket).
- docs-check: both commands exit 0.
- kb-explorer `npm test`: exit 0, reused from 08:04 UTC, unchanged since; 88 node tests, 50 vitest tests.

The first full run failed on `RepositoryConfinementTest#restAnswersARefusedFileLikeAMissingOne`: it
compares the answers for a refused and a missing file, and the new `detail` repeats the requested path.
The test now leaves out that path, as it did with the old `path` field; all else must still be equal.

## Follow-ups

- Other 400 answers of the REST API (a missing `path`, `topK=abc`) may have no Problem+JSON body.
- KS-0019 tunes the search further. One golden query still misses its page with `topK=5`.
- The running Docker stack has the old version until it is rebuilt.

## Verdict

Verdict: GOAL MET
