# Verification — KS-0002: Limit search to related documents

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

Test classes are under `kb-server/src/test/java/io/kbserver/`. All ran in the latest `spec verify`
(`evidence/kb-server-1.log`, `./gradlew check`, exit 0; reports in
`kb-server/build/test-results/test/`). `RelatedSearch` and `Unchanged` are nested classes of
`kb/KnowledgeBaseToolsTest`.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | With `relatedTo` = A only A and B are cited; with B: A, B and C (both directions) | `RelatedSearch#searchIsLimitedToTheEntityAndItsRelatedDocuments` (exact set of cited documents; the unrestricted search cites all six), `index/KnowledgeIndexServiceTest#pathsRestrictTheSearch`, `index/ScopedSearchTest#pathsRestrictTheSemanticAndTheHybridRetriever` (stub embeddings) | PASS |
| AC-2 | Path, id and name give identical answers | `RelatedSearch#relatedToAcceptsPathIdOrName` (string equality) | PASS |
| AC-3 | `relatedDepth=2` adds C, not D; default has no C; 9 answers as 3 and says so | `RelatedSearch#relatedDepthWidensTheScopeAndIsCapped` | PASS |
| AC-4 | `relatedTo` and `type=Guide` must both match | `RelatedSearch#otherFiltersStillApply` (only B cited; with another repository as filter, nothing) | PASS |
| AC-5 | A related section is found although 60 unrelated documents rank higher | `RelatedSearch#relatedSectionIsFoundBelowTheUnrestrictedTop`: unrestricted `topK=5` cites five noise documents and reports "5 of 50 matching sections" (the candidate window is full of noise); with `relatedTo` the only cited document is B. `index/ScopedSearchTest#pathsAreAppliedBeforeTheCandidateWindow` shows the mechanism: the target ranks beyond 50 in a full ranking, is absent from the 50 candidates of an unrestricted `topK=5` search, and is found once the paths are given | PASS |
| AC-6 | The answer names the scope document and the number of documents searched; a document without relations is searched alone and the answer says so | `RelatedSearch#answerStatesTheScope`, `RelatedSearch#deprecatedAndUnresolvedNeighboursAreHandled`. The count is of the documents in the scope; the line reads "<n> documents in scope" | PASS |
| AC-7 | Unknown `relatedTo`: 0 results, names it, points to the overview; ambiguous: lists both candidates, no hits | `RelatedSearch#unknownOrAmbiguousRelatedToRunsNoSearch` (full-text equality for both) | PASS |
| AC-8 | Without `relatedTo` the answer is identical to before; `relatedDepth` alone is ignored | `Unchanged#searchWithoutRelatedToIsUnchanged` (full text recorded from the code before the change, T-1; also with blank `relatedTo` and a stray `relatedDepth`) | PASS |
| AC-9 | Retrieval eval not lower, floors unchanged | `index/RetrievalEvalTest#recallAt5AndMrrMeetBaseline`: before 13 queries, recall@5 1.000, MRR 0.885; after the same (see Automated Evidence for where the figures come from). `RetrievalEvalTest.java` and the golden set are not in the diff | PASS |

## Goal Assessment

The Goal: "add a relatedTo filter to searchKnowledgeBase, so a search can be limited to one entity
and the documents it relates to through the typed relations from KS-0001."

- **Met:** `searchKnowledgeBase(query, relatedTo=…)` resolves the entity by path, id or name and
  searches only its document and the documents related to it; `relatedDepth` widens that up to
  three steps. The restriction is applied inside the retrievers, so it finds sections that an
  unrestricted search would bury (AC-5), which is the point of the ticket. The Spring context test
  shows it on the sample repository: a search around "Fines" covers three documents.
- **Reading of "the documents it relates to":** both directions are included (approved in the
  proposal). Someone reading the Goal literally might expect outgoing relations only; the scope
  line in every answer says how many documents were searched, so the behaviour is visible.
- **Left out on purpose:** relation-name and direction filters in search, a ranking boost for
  closer documents, the REST endpoints and kb-explorer.
- **Semantic retriever:** covered by `ScopedSearchTest` with stub embeddings (no real embedding
  model runs in the tests): semantic-only and hybrid searches stay inside the given paths.
- **Scope count:** the scope line counts the documents in the scope. Other filters, and the default
  exclusion of deprecated documents, can narrow what is actually searched; the wording says "in
  scope" for that reason.

## Policy Review

Reviewed against `git diff` from `4a11369`.

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No names in code; tests use invented documents and the sample repository; `RepositoryNeutralityTest` passes. |
| P-02 | Knowledge repositories are read-only and confined | PASS | `relatedTo` is resolved by `ConceptRelations.lookup` (confined, KS-0001). The scope is a set of known document paths used as index terms, never opened as files. `../../etc/passwd` gives "Results: 0" (test). |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | Two optional parameters appended; the previous Java signatures remain as overloads; the answer changes only when `relatedTo` is used (`Unchanged#searchWithoutRelatedToIsUnchanged`); schema asserted in `KbServerApplicationTests`. REST untouched. |
| P-04 | Retrieval changes are measured | PASS | Search gained a filter; ranking, chunking and indexing are unchanged. Eval before and after: recall@5 1.000, MRR 0.885; floors untouched. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Every AC maps to a test above. The characterisation test and the eval baseline were recorded before any production change (T-1). The semantic-retriever test was added after the review, not before the code. |
| P-06 | Simplicity and dependencies | PASS | One overload, one filter clause, one block in the tool. No library (`TermInSetQuery` is in `lucene-core`), no new index field, no configuration. |
| P-07 | Observability and errors | PASS | `log.info` carries the new parameters; unknown and ambiguous values are answered as text; `spec check` passes. |
| P-08 | Documentation follows behaviour | PASS | Root `README.md`, `kb-server/README.md` and `kb-server/docs/ARCHITECTURE.md` describe the parameters and how the scope is applied. |

## Independent Review

The spec-reviewer agent reviewed the uncommitted change with fresh context. Its verdict: goal met,
eight ACs proven and AC-9 "weak" (figures not in a machine-written artefact), all policies pass, one
major and seven minor findings, no goal gap. The ticket was reopened to implement for them (T-7).

| # | Severity | Finding | Resolution |
|---|---|---|---|
| 1 | major | The path restriction on the semantic retriever was implemented but untested | Fixed: `index/ScopedSearchTest#pathsRestrictTheSemanticAndTheHybridRetriever` with stub embeddings; semantic-only and hybrid hits stay inside the paths |
| 2 | minor | "<n> documents searched" counts the scope, not what other filters leave; no test with a deprecated neighbour | Fixed: wording is "<n> documents in scope"; test `RelatedSearch#deprecatedAndUnresolvedNeighboursAreHandled` |
| 3 | minor | A document whose only relation targets are unresolved was told "it has no related documents" | Fixed: the line adds how many targets are unresolved and points to `getRelatedKnowledge`; same test |
| 4 | minor | The schema test would also pass if the new parameters were required | Fixed: `KbServerApplicationTests` asserts they are not in the schema's `required` list |
| 5 | minor | The AC-5 test did not show that the related section lies outside the 50-candidate window | Fixed: `index/ScopedSearchTest#pathsAreAppliedBeforeTheCandidateWindow` asserts its rank is beyond 50 and that the restricted search still finds it |
| 6 | minor | The eval figures are not in the evidence log | Not fixable here: agents cannot write to `evidence/`, and the eval's log line is not captured when the whole suite runs. The figures are stated under Automated Evidence with how they were obtained |
| 7 | minor | The tool description lost a comma between two filters | Fixed |
| 8 | minor | An ambiguous name is not narrowed by the `repository` filter | Follow-up: consistent with `getRelatedKnowledge` and AC-7 as approved |

`spec verify` was run again after these changes (see below).

## Automated Evidence

`evidence/last-run.json`, run at 2026-12-03T11:37:29Z, after the last code change: result pass;
module kb-server; policy check (changes since main, merge-base `4a11369e`) with no errors and no
warnings; `./gradlew check` exit 0 after 24 s on a clean test run, log `evidence/kb-server-1.log`.
Test reports: 200 tests, 0 failures, 0 skipped.

Retrieval eval: the test passed in that run (floors: recall@5 1.0, MRR 0.8). Its figures are not in
the log of a full run; they were read by running `RetrievalEvalTest` on its own, before the change
(T-1) and after it (11:32Z): both times 13 queries, recall@5 1.000, MRR 0.885. No retrieval code
changed after that measurement (the later edits were answer wording and tests).

## Follow-ups

- **Relation-name and direction filters for scoped search**, if agents turn out to need them
  (optional parameters, compatible).
- **Ranking by distance:** whether closer documents should rank higher needs its own eval data.
- **REST and kb-explorer:** a scoped search in the explorer could follow KS-0003.
- **Ambiguous names and the `repository` filter:** `relatedTo=<name>` with `repository=<r>` could
  pick the one candidate in that repository instead of listing all candidates.
- **Eval figures in the evidence:** have `RetrievalEvalTest` write recall@5 and MRR somewhere the
  verify log keeps them, so the before/after comparison does not rest on a separate run.
- **Refactor:** `KnowledgeIndexService.search` now has six overloads; a filter record would tidy
  them (about thirty call sites).

## Verdict

Verdict: GOAL MET
