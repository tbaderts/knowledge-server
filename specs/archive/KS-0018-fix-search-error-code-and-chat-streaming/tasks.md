# Tasks — KS-0018: Fix search, error code and chat streaming bugs

> **Stage 3 of 3 — the executable plan.** The implement stage works top to bottom and ticks each
> box only when its `verify:` check passes. Keep tasks small (one focused change, about one
> red→green cycle) and in dependency order:
>
> 1. Contracts (oms-contracts) and regeneration
> 2. Migration (new Liquibase changelog)
> 3. Behaviour, one task per AC or slice: write the failing test, implement, make it green
> 4. Wiring: API, messaging, configuration
> 5. Observability (logs, metrics)
> 6. Knowledge base and docs
> 7. Last task: `Run the policy check` with verify: `node specs/tools/spec.mjs check` exits 0. The
>    full `spec verify` run comes at the verify stage, after the reviews
>
> Format, which the gate parses:
>
> ```
> - [x] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.omslab.core…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Record the retrieval eval before the change (AC-2)
  - files: specs/changes/KS-0018-fix-search-error-code-and-chat-streaming/tasks.md (Notes)
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.RetrievalEvalTest' --rerun` passes and Notes hold recall@5 and MRR
- [x] **T-2** Rank from a candidate pool that does not depend on topK: failing test for the three modes, then the constant (AC-1)
  - files: kb-server/src/test/java/io/kbserver/index/TopKRankingTest.java, kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.*'` passes; the eval metrics are not lower than in T-1 (AC-2)
- [x] **T-3** Answer 404 Problem+JSON for a missing, escaping or malformed document path (AC-3)
  - files: kb-server/src/main/java/io/kbserver/docs/DocumentNotFoundException.java, kb-server/src/main/java/io/kbserver/docs/DocumentRepository.java, kb-server/src/main/java/io/kbserver/api/KnowledgeApiController.java, kb-server/src/test/java/io/kbserver/api/KnowledgeApiControllerTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.api.KnowledgeApiControllerTest' --tests 'io.kbserver.docs.*'` passes
- [x] **T-4** Answer 400 Problem+JSON for topK below 1 on the three search endpoints (AC-4)
  - files: kb-server/src/main/java/io/kbserver/api/KnowledgeApiController.java, kb-server/src/test/java/io/kbserver/api/KnowledgeApiControllerTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.api.KnowledgeApiControllerTest'` passes
- [x] **T-5** Prove that text after a tool call reaches the client while the model still writes (AC-7)
  - files: kb-server/src/test/java/io/kbserver/chat/StubHttpServer.java, kb-server/src/test/java/io/kbserver/chat/AnthropicStub.java, kb-server/src/test/java/io/kbserver/chat/ChatStreamingAnthropicTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.*'` passes, and the new test fails when the text is held back on purpose
- [x] **T-6** Do not retry a 4xx answer in kb-explorer (AC-5)
  - files: kb-explorer/src/services/httpError.ts, kb-explorer/src/services/queryClient.ts, kb-explorer/src/services/api.ts, kb-explorer/src/App.tsx, kb-explorer/src/App.queries.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/App.queries.test.tsx` passes
- [x] **T-7** Name sections and documents in the header of the search results (AC-6)
  - files: kb-explorer/src/okf/search.ts, kb-explorer/src/okf/search.test.ts, kb-explorer/src/components/SearchResults.tsx, kb-explorer/src/App.test.tsx
  - verify: `cd kb-explorer && npm test && npm run lint && npx tsc -b` passes
- [x] **T-8** Update the READMEs and `.env.example`
  - files: kb-server/README.md, kb-explorer/README.md, .env.example
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-9** Measure hybrid search with topK 5 with real embeddings, before and after (AC-2)
  - files: specs/changes/KS-0018-fix-search-error-code-and-chat-streaming/tasks.md (Notes)
  - verify: Notes hold recall@5 and MRR for topK 5 and 20 of the changed server; recall@5 for topK 5 is at least 0.962
- [x] **T-10** Run the policy check
  - files: none
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

- Retrieval eval before the change (T-1, 2026-12-30, BM25 only, 13 sample queries): recall@5 1.000,
  MRR 0.885.
- Retrieval eval after the change (T-2): recall@5 1.000, MRR 0.885, unchanged as expected, because the
  eval asks for 20 results and the pool for 20 was 200 before.
- T-2 also adapts `ScopedSearchTest#pathsAreAppliedBeforeTheCandidateWindow`: its scenario is built
  around the pool size, so it now uses 210 noise pages and a pool of 200. Its assertions are the same.
- Hybrid search with real embeddings (T-9, 2026-12-30, `baai/bge-m3` through OpenRouter, 285 documents,
  52 golden queries of the oms repository, both servers over the same pages):

  | Mode, topK | Before: recall@5 / MRR | After: recall@5 / MRR |
  |---|---|---|
  | keyword, 20 | 1.000 / 0.897 | 1.000 / 0.897 |
  | semantic, 20 | 0.962 / 0.797 | 0.962 / 0.797 |
  | hybrid, 20 | 1.000 / 0.899 | 1.000 / 0.899 |
  | hybrid, 5 | 0.962 / 0.888 | 0.981 / 0.894 |

  The page of the Goal's example query ranks 3rd with topK 5, 20 and 50 (before: absent with 5). The one
  query still missed with topK 5 finds its page further down: `topK` counts sections, and five sections
  can come from fewer than five documents, while the metric looks at five documents.
- Found by the full run: `RepositoryConfinementTest#restAnswersARefusedFileLikeAMissingOne` compares the
  answers for a refused and a missing file. It used to leave out the `path` field that repeats the request;
  now it leaves out the same path in `detail`. All else must still be equal.
