# Design — KS-0018: Fix search, error code and chat streaming bugs

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- **Search.** `KnowledgeIndexService.search` asks BM25 and the vector search for
  `max(50, topK * 10)` candidates each, fuses them by Reciprocal Rank Fusion, keeps one hit per
  citation, sorts and cuts to `topK`. A section that only one retriever has in its pool gets half a
  score, so the size of the pool changes the order. The vector search is approximate, so its own
  order can change with the pool as well.
- **REST errors.** `KnowledgeApiController` maps only `UnknownRepositoryException` (400
  Problem+JSON). `DocumentRepository.readResolved` throws `IllegalArgumentException` for a missing or
  confined path, and `subList(0, -1)` fails for a negative `topK`; both become 500.
- **Explorer.** `App` creates `new QueryClient()`, whose default is three retries for every error.
  `services/api.ts` throws a plain `Error`, so the status is lost. `SearchResults` prints
  `results.length` followed by "documents".
- **Chat.** `KnowledgeChatService.step` forwards each text piece as it arrives. No test proves it:
  `StubHttpServer` sends every answer in one piece.

Closest examples: `unknownRepository` (error mapping), `ChatProviderAnthropicTest` (chat over a stub),
`okf/search.ts` with `search.test.ts` (explorer logic).

## Approach

| Proposal item | Where |
|---|---|
| Pool independent of `topK` | `KnowledgeIndexService.search`: a pool of `CANDIDATES = 200`, more only for lists above 50 (see Alternatives & Decisions) |
| 404 for missing documents | New `docs/DocumentNotFoundException extends IllegalArgumentException`, thrown by `readResolved`; handler in `KnowledgeApiController` |
| Malformed paths (a NUL character) are also "not found" | `DocumentRepository.inside` returns null on `InvalidPathException` |
| 400 for `topK` below 1 | `KnowledgeApiController.checkedTopK`, called by the three search endpoints before the search; handler for the new `InvalidTopKException` |
| No retry of a 4xx | New `kb-explorer/src/services/httpError.ts` (`HttpError` with `status`), thrown by the GET calls of `api.ts` with the same messages; new `services/queryClient.ts` with `createQueryClient()`, used by `App` as its default |
| Both counts | `okf/search.ts`: `resultCount(hits)` gives "3 sections in 2 documents"; used by `SearchResults` |
| Streaming regression test | `StubHttpServer.Response` can carry an `Iterable<String>` of pieces, each written and flushed separately; `AnthropicStub` gets a variant that waits before its last piece |
| Chat documentation | `kb-server/README.md` › Chat, `.env.example` |

200 is the pool that `topK=20` uses today. kb-explorer always asks for 20 and the retrieval eval too, so
their rankings do not change; only shorter lists do, and they become the top of that same ranking.
For `topK` above 200 the pool grows with it, so that a caller still gets as many results as asked.

## Contract Changes

MCP: none in names, parameters or format. The "further matching sections" number can be higher for
short lists.

REST, additive error answers in the existing Problem+JSON form:

```
GET /api/kb/documents/read?path=sample/none.md        (also /documents/sections)
404 application/problem+json
{"title": "Document not found", "status": 404,
 "detail": "Document not found in the configured knowledge repositories: sample/none.md"}

GET /api/kb/search/hybrid?query=x&topK=0              (also /keyword, /semantic)
400 application/problem+json
{"title": "Invalid topK", "status": 400, "detail": "topK must be at least 1, was 0"}
```

Compatible: a 500 becomes a 404 or 400. `topK=0` used to give an empty list and now gives 400, as the
proposal says; kb-explorer never sends it. The detail repeats the requested path and never a host path.

## Data & Persistence

None — the index is in memory, and the embedding cache does not depend on the pool size.

## Events & Messaging

None — the server has no messaging. The chat events keep their shape.

## Domain, State & Orchestration

- `topK` is checked before the search starts, outside the `Mono`, like the repository filter.
- MCP `readKnowledgeBase` catches the exception as before (`DocumentNotFoundException` is still an
  `IllegalArgumentException`) and returns the same text.
- Retry rule in the explorer: an `HttpError` with a status from 400 to 499 is not retried. Everything
  else (5xx, network failure) keeps the library's default of three retries with growing delays.

## Alternatives & Decisions

- **Decision: a fixed pool of 200** — rejected: `topK * 40` (still depends on `topK`); 50 (would change
  the explorer's ranking and lower recall); 500 (more work per query with no measured gain; tuning
  belongs to KS-0019).
- **Decision: a specific exception for missing documents** — rejected: mapping every
  `IllegalArgumentException` to 404, which would hide programming errors.
- **Decision: 404 also for a path outside the repositories** — a different code would tell a caller
  that such a file exists.
- **Decision: the retry rule lives in one place, the query client** — rejected: `retry: false` per
  query, which would also drop the useful retries of a server that is starting.
- **Decision: no code change for chat streaming** — the API sends the burst (proposal, item 4).
  Rejected: `thinking: between_tools` and `tool_choice: none` (measured, no effect), and splitting the
  finished text to imitate streaming (adds delay).
- **Changed during verification: the pool for lists above 50 results** — the approach above says
  `Math.max(200, topK)`. The code review showed that this leaves long lists short, because the chunks of
  one section are merged into one hit after the pool is cut (a test got 67 of 200 results). The pool is
  now `max(200, 4 * topK)`, limited to the number of chunks in the index. For `topK` up to 50 it is
  still 200, so the acceptance criteria and the measurements are unaffected; above that (REST only) the
  order can differ, and the README says so. Rejected: the old factor of 10 above 20, which would change
  the order between 20 and 50.
- No new dependency.

## Risks & Mitigations

- **More work per short query.** Up to 200 instead of 50 candidates per retriever; the explorer already
  does this for every search. The eval and the normal tests would show a problem.
- **The streaming test could depend on timing.** The stub waits for a signal that the test gives when it
  has received the first text event, not for a fixed time. If text is held back, the wait ends after
  10 seconds and the test fails.
- **The eval has no embeddings**, so it cannot show the gain in hybrid mode. Hybrid search with
  `topK=5` is therefore also measured by hand with the OpenRouter embeddings, before (0.962 recall@5)
  and after, and recorded in verification.md. The questions go to the provider that is configured
  for them anyway.

## Test Strategy

| AC | Level (unit / web / component) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | unit, embeddings from a stub model | `index/TopKRankingTest#aShorterListIsTheTopOfALongerOne` (new, one run per mode) | Over 300 generated sections, the citations for `topK` 5 and 20 equal the start of those for 20 and 50 |
| AC-2 | eval | `index/RetrievalEvalTest#recallAt5AndMrrMeetBaseline` (existing, floors untouched) | Recall@5 and MRR; logged numbers before and after are recorded |
| AC-3 | web | `api/KnowledgeApiControllerTest#missingDocumentIs404ProblemJson` (new, both endpoints; missing, `../`, absolute and malformed paths) | 404, Problem+JSON, no host path in the body |
| AC-4 | web | `api/KnowledgeApiControllerTest#topKBelowOneIs400ProblemJson`, `#topKOfOneReturnsAtMostOneHit` (new, three endpoints) | 400, Problem+JSON, detail names `topK`; 200 with at most one hit |
| AC-5 | component | `kb-explorer/src/App.queries.test.tsx` (new; real `api.ts`, stubbed `fetch`, no injected client) | One request to `/documents/read` on 404 and the error is shown; a second request after a 500 |
| AC-6 | unit and component | `kb-explorer/src/okf/search.test.ts` (count text), `kb-explorer/src/App.test.tsx` (header) | "3 sections in 2 documents", "1 section in 1 document" |
| AC-7 | integration over HTTP | `chat/ChatStreamingAnthropicTest#textReachesTheClientWhileTheModelStillWrites` (new, real port) | The first text event arrives, after a tool call, before the stub sends its last piece |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Tests generate neutral texts or use the sample library |
| P-02 | Knowledge repositories are read-only and confined | comply | Resolution is unchanged; the 404 tests include escaping and absolute paths |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | Success answers unchanged; only wrong 500s and `topK=0` change |
| P-04 | Retrieval changes are measured | comply | Eval before and after, floors untouched; hybrid measured as well |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Each AC has a test above. AC-7 guards behaviour that already works |
| P-06 | Simplicity and dependencies | comply | A constant, two small exceptions, two small explorer files; no dependency |
| P-07 | Observability and errors | comply | Problem+JSON through the existing pattern, SLF4J |
| P-08 | Documentation follows behaviour | comply | READMEs and `.env.example`, see below |

## Knowledge Base Updates

- `kb-server/README.md`: Querying (the candidate pool), REST API (404 and 400), Chat (which Claude
  models were seen to stream after a tool call, with the date of the measurement).
- `kb-explorer/README.md`: Search (the header counts sections and documents).
- `.env.example`: a short note at `CHAT_MODEL`.
