# Proposal — KS-0018: Fix search, error code and chat streaming bugs

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Testing the Docker stack on 2026-12-30 with embeddings and chat switched on showed four problems
(ticket Goal). They affect people who use kb-explorer and agents that search through MCP.

1. **A short result list is not the top of a longer one.** The number of candidates that each
   retriever contributes is `max(50, topK * 10)`, so `topK` changes the ranking itself. A page that
   ranks 3rd with `topK=20` is missing with `topK=5`, which is the MCP default. On 52 golden queries,
   hybrid recall@5 is 1.000 when 20 results are requested and 0.962 when 5 are.
2. **Client mistakes are reported as server errors.** A missing document, a path outside the
   repositories and `topK=-1` (semantic search) answer 500. kb-explorer then repeats the request for
   the missing document three more times before it shows the error.
3. **The result count names the wrong thing.** The header says "20 documents", but it counts
   sections, and one document can appear several times.
4. **Chat answers can arrive in one burst.** The cause that the Goal suspects, the client library, is
   not confirmed; the measurements point to the Anthropic API:

   | Setup | Text arrives |
   |---|---|
   | kb-server against a stub that sends one word per 200 ms, also after a tool call | word by word |
   | API called directly, `claude-sonnet-5-5`, no tool result in the conversation | word by word |
   | API called directly, `claude-sonnet-5-5` (3 of 3) and `claude-sonnet-5-6` (1 of 1), after a tool result | all at once, at the end |
   | The same with `thinking: between_tools`, and with `tool_choice: none` (`claude-sonnet-5-5`, 1 of 1 each) | all at once, at the end |
   | API called directly, `claude-haiku-5-5`, after a tool result | word by word |

   A likely reason, inferred from Anthropic's documentation and not stated there: these Sonnet models
   return longer text before a tool call as a separate "progress update" block, so the API cannot send
   the text before it knows whether a tool call follows. kb-server passes on each piece when it gets
   it. No request setting that was tried changes this, so kb-server cannot fix it for these models.

If nothing is done, agents miss good pages with the default settings, and errors and counts mislead.

## What Changes

- Search ranks from a candidate pool that does not depend on `topK`. A shorter list is the beginning
  of a longer one. The `totalMatches` count that MCP search reports can be higher for short lists.
- `GET /api/kb/documents/read` and `/documents/sections` answer 404 Problem+JSON for a document that
  does not exist or a path outside the repositories (was 500).
- `GET /api/kb/search/keyword`, `/semantic` and `/hybrid` answer 400 Problem+JSON for `topK` below 1.
- kb-explorer does not repeat a request that was answered with a 4xx code.
- The header above the search results names both counts, for example "20 sections in 12 documents
  for “…”".
- Chat: no change in behaviour. A test guards that kb-server streams after a tool call. The
  documentation says which Claude models were seen to stream after a search and which send the answer
  in one piece.

## Scope

### In scope

- The four problems above in kb-server and kb-explorer, with tests and documentation.
- The retrieval eval before and after the ranking change.

### Out of scope

- Changing the default chat model (it is already `claude-haiku-5-5`) or this computer's `.env`.
- Making `claude-sonnet-5-5` or `claude-sonnet-5-6` stream after a tool call: the API decides that.
- Simulated streaming, which would add delay to an answer that is already complete.
- Tuning the search further (fusion weights, chunking, embedding model): KS-0019.
- How MCP tools handle a missing document or a `topK` below 1; they already answer readably.

## Acceptance Criteria

- **AC-1** — Given an index with embeddings and more than 50 matching sections, when the same query runs with `topK` 5, 20 and 50 in keyword, semantic and hybrid mode, then in each mode the 5 results are the first 5 of the 20, and the 20 are the first 20 of the 50, in the same order.
- **AC-2** — Given the golden queries of the sample knowledge base, when the retrieval eval runs after the change, then every existing floor passes unchanged and no recorded metric is lower than before the change.
- **AC-3** — Given a running REST API, when `/documents/read` or `/documents/sections` is called with a document that does not exist or with a path outside the repositories (`../`), then the answer is 404 with content type `application/problem+json` and contains no host path.
- **AC-4** — Given a running REST API, when `/search/keyword`, `/search/semantic` or `/search/hybrid` is called with `topK` 0 or -1, then the answer is 400 with content type `application/problem+json` and names `topK`; with `topK=1` it is 200 with at most one result.
- **AC-5** — Given kb-explorer with its production query settings, when a request is answered with 404, then it is sent exactly once and the error is shown; when a request is answered with 500, then it is still retried.
- **AC-6** — Given a search with 3 results from 2 documents, when kb-explorer shows them, then the header says "3 sections in 2 documents"; with 1 result it says "1 section in 1 document".
- **AC-7** — Given an Anthropic stub that sends its answer in pieces with pauses after a tool call, when a chat request runs through kb-server, then the first text event reaches the client before the stub has sent the last piece.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server, kb-explorer |
| Contracts (REST / MCP) | REST: 500 becomes 404 or 400 for the cases above; `topK` 0 becomes 400. Success responses, MCP tool names and parameters are unchanged |
| Data (tables, migrations) | none; the embedding cache stays valid |
| Events / Kafka topics | none |
| Consumers | kb-explorer (adapted here); MCP clients get better short lists |
| Knowledge base | `kb-server/README.md` (search, REST errors, chat models), `kb-explorer/README.md` where it describes the result list, `.env.example` (chat model note) |

## Open Questions

- [resolved] What can this ticket deliver for chat streaming, since the burst comes from the API? → assumption: a regression test and documentation; the user chooses the model. The requester confirms this with the proposal approval, because Goal item 4 cannot be met in full for `claude-sonnet-5-5`.
- [resolved] Should the header count sections, documents or both? → assumption: both, because either number alone was misleading.
- [resolved] Is a path outside the repositories a 404 or a 400? → 404, as the Goal says; it also does not reveal whether such a file exists.
