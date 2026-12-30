# Verification — KS-0019: Measure and tune search with embeddings

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

All tests ran and passed in the verify run (`evidence/kb-server-1.log`, reports in
`kb-server/build/test-results/test`).

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Without a provider: keyword figures, floors, "not measured", no network | `RetrievalEvalTest#recallAt5AndMrrMeetBaseline`, `RetrievalEvalReportTest#withoutVectorsOnlyKeywordSearchIsMeasured`. No network call follows from the code, no test asserts it: this path has no embedding model and does not start the application | PASS |
| AC-2 | With a provider: three modes; a missing vector fails the run | `RetrievalEvalReportTest#withAProviderEveryModeIsMeasured` (the application against a stub API), `#aMissingVectorFailsTheRun`, `#anUnembeddedQueryFailsTheRun`, `#aQueryThatFailsOnceFailsTheRun`, `#aProviderWithoutAKeyFailsTheRun`; four real runs in [measurements.md](measurements.md) | PASS |
| AC-3 | Everyday set separate, without effect on the floors | `RetrievalEvalReportTest#everydayQueriesAreReportedSeparately` | PASS |
| AC-4 | `relatedTo` limits the results; unknown or ambiguous fails with the query | `RetrievalEvalReportTest#relatedToLimitsTheResults`, `#anUnknownRelatedToFailsTheRun`, `#anAmbiguousRelatedToFailsTheRun`; `ConceptRelationsTest#scopeIsTheDocumentAndItsNeighboursInBothDirections` | PASS |
| AC-5 | A left-out folder is not searched or sent, but readable | `SearchExcludeTest#aLeftOutFolderIsNotSearched` (all modes, texts sent), `#itsPagesStayReadable`, `#aLinkIntoOrFromALeftOutFolderDoesNotBringItsPagesBack` | PASS |
| AC-6 | Empty: as before; absolute or `..`: no start, names the setting | `RepositoryPropertiesTest#foldersAreNormalised`, `#aFolderOutsideTheRepositoryIsRefused`, `#anInvalidFolderInTheEnvironmentStopsTheBinding`; `ComposeRepositorySettingsTest`; the other index tests run with an empty setting. The refusal is proven where the settings are bound, not by a full start | PASS |
| AC-7 | Embedded text by the outcome of (a): rule not met, unchanged | [measurements.md](measurements.md); `KnowledgeIndexServiceTest#theEmbeddedTextIsTheSectionText` | PASS |
| AC-8 | Metadata by the outcome of (b): rule not met, unchanged | [measurements.md](measurements.md); `SectionChunkerTest#metadataHasTitleDescriptionAndTags` | PASS |

## Goal Assessment

The goal asks for a measurement of semantic search, a way to leave folders out, and two experiments kept
only if they measurably help. All of it is delivered.

- Ranking did **not** improve: both experiments failed the rule fixed beforehand and were removed. The
  gain of this ticket is the measurement and the folder setting.
- (a) was a trade: everyday recall@5 rose from 0.700 to 0.767, golden hybrid MRR fell by 0.026. Whoever
  values everyday questions more may decide otherwise; the figures are recorded.
- (b) tested only the id, since no page of the measured repository has `names`.
- `storyboards` stays in the results of the running server until the requester sets the variable.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | `RepositoryNeutralityTest`; names of the measured repository only in `specs/` |
| P-02 | Knowledge repositories are read-only and confined | PASS | Nothing is written; confinement code unchanged; folders outside the repository are refused |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | No tool, endpoint or answer changed; the setting is additive |
| P-04 | Retrieval changes are measured | PASS | Before and after on the oms repository are identical: golden hybrid 1.000 / 0.899, everyday hybrid 0.700 / 0.476. Sample: 1.000 / 0.885 before, 1.000 / 0.893 after, only because a 14th query was added. Floors unchanged |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | See above; tests failed before each change |
| P-06 | Simplicity and dependencies | PASS | No new dependency, no switch for the experiments |
| P-07 | Observability and errors | PASS | Warning for a missing folder; the startup log shows the number of embedded sections; the eval prints to stdout, in a test only |
| P-08 | Documentation follows behaviour | PASS | Both READMEs, `.env.example`, `application.yml`; docs-check passes |

## Reviews

| Review | Ran | Findings |
|---|---|---|
| code-review | yes (two rounds) | 9 |
| security-review | n/a: no security-relevant path is changed | 0 |
| acceptance-review | yes (verdict MET) | 4 |

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | A symbolic link brings pages of a left-out folder back | fixed | Real paths are compared; `SearchExcludeTest#aLinkIntoOrFromALeftOutFolderDoesNotBringItsPagesBack` |
| F-2 | code-review | The folder of one repository hides pages of a nested repository | fixed | Only the repository that names the document decides; `#theFolderOfOneRepositoryDoesNotHideAnotherRepository` |
| F-3 | code-review | Only the new variable set: the server serves nothing | fixed | It stops the start with a message; `RepositoryPropertiesTest#foldersWithoutARepositoryStopTheBinding` |
| F-4 | code-review | The eval demands a golden query for a left-out folder | fixed | The coverage check skips it; checked with a copy of the sample |
| F-5 | code-review | The keyword run ignores the configured relation keys | fixed | It reads `KNOWLEDGE_RELATIONS_KEYS`; checked with and without the key |
| F-6 | code-review | With the outer repository listed first, a nested one follows the outer one's folders | rejected | Out of scope: search named nested documents after the first repository before this ticket. The README says to list the inner one first |
| F-7 | code-review | A search without results is reported as a missing vector | fixed | `RetrievalEvalReportTest#aSearchWithoutResultsIsAMissNotAMissingVector` |
| F-8 | code-review | A provider set in the environment wins over the one asked for | fixed | `#theAskedProviderWinsOverTheOneOfTheEnvironment` |
| F-9 | code-review | On a read error a left-out page could be searched | fixed | It is left out and logged; no test, the error is hard to cause |
| F-10 | acceptance-review | A query that fails only once gives false figures | fixed | `#aQueryThatFailsOnceFailsTheRun` |
| F-11 | acceptance-review | The comment on the sample floors is outdated | fixed | Comment updated; see P-04 |
| F-12 | acceptance-review | Two behaviours are missing in the design | fixed | Added to Alternatives & Decisions |
| F-13 | acceptance-review | Follow-ups are empty | fixed | See below |

## Automated Evidence

`evidence/last-run.json`, 2026-12-30 08:45 UTC, result pass: policy check without errors or warnings;
kb-server `./gradlew check` exit 0 (444 tests, 0 failures, 1 skipped: a test for file systems that ignore
case); docs-check and its tests exit 0.

## Follow-ups

- oms repository: add the everyday queries of [oms-queries.yaml](oms-queries.yaml) to its golden file and
  document the folder setting.
- Requester: add `KB_REPO_SEARCH_EXCLUDE=storyboards` to `.env` and rebuild the containers.
- Measure `names` again once pages use the key.
- Nested repositories: name a document after the innermost repository (F-6), if anyone needs it.

## Verdict

Verdict: GOAL MET
