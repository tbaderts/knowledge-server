# Verification — KS-0017: Support OpenRouter embeddings next to Ollama

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

All tests ran and passed in the run of 2026-12-29T09:04Z (`evidence/kb-server-1.log`, reports in
`kb-server/build/test-results/test`).

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Ollama stays the default, unchanged | `EmbeddingProviderOllamaTest#defaultProviderAsksOllama`, `EmbeddingProviderEnvironmentTest#selectsTheEmbeddingModel` | PASS |
| AC-2 | Hybrid search through OpenRouter | `EmbeddingProviderOpenRouterTest#searchIsHybridThroughOpenRouter`, `OpenRouterEmbeddingModelTest#sendsTheConfiguredModelAndDataCollection` | PASS |
| AC-3 | No key: keyword search and one warning | `EmbeddingProviderMissingKeyTest#startsWithKeywordSearch` | PASS |
| AC-4 | Unknown provider: keyword search and one warning | `EmbeddingProviderUnknownTest#startsWithKeywordSearch` | PASS |
| AC-5 | A rejection costs one request; a failed batch stays findable | `EmbeddingServiceTest#aRejectionEndsTheRun`, `#aFailedBatchLeavesOnlyItsSectionsWithoutVectors`, `#aSectionOfAFailedBatchIsFoundByKeyword` | PASS |
| AC-6 | The key shows up nowhere | `EmbeddingProviderOpenRouterKeyTest#keyNeverLeaks`, `EmbeddingProviderOpenRouterTest#keyNeverLeaks` | PASS |
| AC-7 | Restart uses the cache; another model embeds again | `EmbeddingServiceTest#aRestartUsesTheCache`, `#anotherModelEmbedsAgain` | PASS |
| AC-8 | Compose passes the settings; the example lists them | `ComposeEmbeddingSettingsTest#composePassesTheSettings`, `#envExampleListsThem`; `docker compose config` resolves this computer's `.env` to `openrouter`, `baai/bge-m3`, `deny`, enabled | PASS |

## Goal Assessment

The goal was a `.env` that uses OpenRouter for embeddings on this computer, with the key added later.
`.env` now selects OpenRouter with embeddings on, and the key line is there and empty. Until the key is
entered, search is keyword only.

Not proven: **no real call to OpenRouter was made**, because no key was available. The request shape,
the model and the existence of a host for `data_collection: deny` rest on OpenRouter's documentation and
a stub server. The Docker image was not built or started either. After entering the key, the requester
runs `docker compose up -d --build kb-server`; the log line `[Index] Indexed … (vector search: enabled …)`
shows that it works.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Provider settings only; `RepositoryNeutralityTest` passes |
| P-02 | Knowledge repositories are read-only and confined | PASS | No new path input |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | No shape changes; `McpToolContractTest` passes |
| P-04 | Retrieval changes are measured | PASS | `RetrievalEvalTest`, sample, keyword search: recall@5 1.000 and MRR 0.885 before and after. Hybrid search through OpenRouter was not measured (no key) |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | See above. The client and the service were written together with their tests, review fixes test-first or with their tests |
| P-06 | Simplicity and dependencies | PASS | No new dependency |
| P-07 | Observability and errors | PASS | SLF4J warnings that name the cause; no `System.out` |
| P-08 | Documentation follows behaviour | PASS | Both READMEs, three diagrams, `.env.example`; oms follow-up below |

## Reviews

| Review | Ran | Findings |
|---|---|---|
| code-review | yes | 16 |
| security-review | n/a: the CLI printed "not required: no security-relevant path is changed" | 0 |
| acceptance-review | yes | 8 |

Code review ran in four rounds (8, 3, 4 and 1 findings), the acceptance review in two (6 and 2).

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | A model with more than 1024 dimensions left no search at all | fixed | Refused with a warning, keyword search; `#aModelWithTooManyDimensionsLeavesKeywordSearch`; documented |
| F-2 | code-review | One zero or odd-length vector made the index fail, also after a restart | fixed | Neither indexed nor cached; `#anUnusableVectorIsNeitherIndexedNorCached` |
| F-3 | code-review | Refused texts could end the run for all others | fixed | A batch counts as failed only without any vector; `#batchesWithRefusedTextsDoNotEndTheRun` |
| F-4 | code-review | A short rate limit leaves the rest without vectors until a restart | rejected | "No retry" is a decision of the approved design; follow-up |
| F-5 | code-review | HTTP 403 may mean that moderation refused one text | rejected | AC-5 fixes 403 as the end of the run; the log hint now names moderation |
| F-6 | code-review | Another Ollama model got the mxbai query instruction | fixed | The default prefix belongs to the model; compose passes the prefix settings |
| F-7 | code-review | Vectors could be cached under another model's name | fixed | The model in use decides; `#theModelNameIsTheOneInUse` |
| F-8 | code-review | A blank or refused query paused semantic search for five minutes | fixed | `#aRefusedOrBlankQueryDoesNotPauseSemanticSearch` |
| F-9 | code-review | Ollama's "model not found" no longer ended the run or paused queries | fixed | Own exception type for refused texts; `#anotherProvidersErrorsCountAsFailures` |
| F-10 | code-review | A wrong setting answered with 400 was blamed on the texts and never ended the run | fixed | The message names model and data collection; `#refusalsBeforeAnythingWorkedEndTheRun` |
| F-11 | code-review | One refused text cost its whole batch the vectors | fixed | The batch is sent again text by text; `#aRefusedTextCostsOnlyItsOwnVector` |
| F-12 | code-review | A failure while sending text by text lost the vectors already received | fixed | `#aFailureWhileSendingTextByTextKeepsTheVectorsReceived` |
| F-13 | code-review | With a filled cache a wrong setting never ended the run | fixed | `#aWrongSettingEndsTheRunAlsoWithACache` |
| F-14 | code-review | On a first run a refused batch was not split | fixed | Batches are always split |
| F-15 | code-review | A batch without any vector counted as a success | fixed | `#unusableVectorsOnlyEndTheRun` |
| F-16 | code-review | 48 or more permanently refused sections can block new ones after a restart | rejected | Not possible with the default model, which takes every section; the opposite rule caused F-13. Documented in the README |
| F-17 | acceptance-review | `ScopedSearchTest` broke on the new constructor | fixed | Its stub passes an empty model provider |
| F-18 | acceptance-review | The AC-5 keyword test would pass without the failed section | fixed | It finds that section by a unique phrase, for both failure kinds |
| F-19 | acceptance-review | README: "every answer reports keyword only" is not always true | fixed | Sentence corrected; follow-up for the mode |
| F-20 | acceptance-review | An explicit Spring AI selection of `openrouter` worked without a key | fixed | `#anExplicitSelectionOfOpenRouterStillNeedsAKey` |
| F-21 | acceptance-review | Too long vectors from an old cache were not checked | fixed | `#aCachedVectorThatIsTooLongIsAskedForAgain` |
| F-22 | acceptance-review | The comment in `.env` still named Ollama | fixed | Comment corrected |
| F-23 | acceptance-review | The check of F-20 was case-sensitive and its warning did not name the key | fixed | Same test, extended |
| F-24 | acceptance-review | design.md missed two behaviours | fixed | Added |

## Automated Evidence

`evidence/last-run.json`, 2026-12-29T09:06Z, result pass:

- policy check: no errors, no warnings;
- kb-server `./gradlew check`: exit 0 after 146 s; 379 tests, 0 failures, 1 skipped (in
  `ConceptRelationsTest`, not touched by this ticket);
- docs-check `node docs-check.mjs --root ../..`: exit 0; `npm test`: exit 0.

## Follow-ups

- Run once with a real key and record the hybrid retrieval result.
- Retry a batch after HTTP 429 or 529, if rate limits turn out to matter (F-4).
- `KnowledgeIndexService` says "hybrid" when the index has vectors but the query could not be embedded (F-19).
- oms: add the new variables to the settings table of `oms-knowledge-base/tools/knowledge-server.md`.

## Verdict

Verdict: GOAL MET
