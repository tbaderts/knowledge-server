# Proposal — KS-0017: Support OpenRouter embeddings next to Ollama

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Goal (ticket.md): configure `.env` so that the knowledge server uses OpenRouter for embeddings on
this computer; the requester adds the key later.

The computer has no GPU and no Ollama, and Ollama is the only embedding provider the server knows
(`EmbeddingService`, `spring.ai.ollama.*`). So today search there is keyword only (BM25): a question
that shares no words with a page does not find it. Settings in `.env` alone cannot change that.
OpenRouter offers an OpenAI-compatible embeddings endpoint (`POST /api/v1/embeddings`), so a hosted
model can take the place of the local one. Without this change, semantic search stays unavailable on
every machine that cannot run Ollama.

## What Changes

- **Provider selection (additive configuration):** `knowledge.index.embeddings.provider` = `ollama`
  (default, as today) or `openrouter`.
- **With `openrouter`:** section texts and search queries are embedded by OpenRouter with a
  configurable model, default `baai/bge-m3`. The key comes only from the environment
  (`OPENROUTER_API_KEY`). Requests ask OpenRouter to use only providers that do not collect data
  (`provider.data_collection: deny`), unless this is configured otherwise.
- **Without a key, with a rejected key, or when OpenRouter fails:** the server starts and works, and
  search falls back to keywords, as it does today without Ollama. The log says why.
- **`docker-compose.yml` and `.env.example`:** `EMBEDDINGS_PROVIDER`, `EMBEDDINGS_MODEL`,
  `OPENROUTER_API_KEY`.
- **This computer's `.env`** (git-ignored) selects OpenRouter with embeddings enabled and an empty
  key for the requester to fill in.
- Documentation: both READMEs, with a note on what is sent to OpenRouter.

No breaking change: without new settings the server behaves as before.

## Scope

### In scope

- The provider, model, key and data-collection settings; the OpenRouter embedding calls.
- Tests for every AC against a stub server; README, `.env.example` and compose updates.
- The `.env` of this computer.

### Out of scope

- Chat through OpenRouter; other hosted embedding providers.
- Fallback from one provider to another; choosing a provider per request or in the UI.
- Changes to chunking, ranking or the MCP and REST shapes.
- Cost tracking or budgets.
- Pointing this computer's `.env` at another knowledge repository.

## Acceptance Criteria

- **AC-1** — Given no embedding provider is configured, when the server indexes and searches, then
  embeddings are requested from Ollama with the configured Ollama model and query prefix, as before,
  and no request goes to OpenRouter.
- **AC-2** — Given provider `openrouter`, an API key and no other embedding setting, when the server
  indexes the knowledge base and a client calls `searchKnowledgeBase`, then the stub OpenRouter
  server receives `POST …/embeddings` requests with that key as bearer token, model `baai/bge-m3`,
  `provider.data_collection` = `deny` and the section and query texts without an instruction prefix;
  and the answer reports the hybrid mode with a semantic rank on its hits. Given another model or
  data-collection value is configured, that value is sent instead.
- **AC-3** — Given provider `openrouter` and an empty or missing API key, when the server starts and
  a client searches, then it starts, sends no embedding request, returns keyword results with mode
  `BM25 keyword only`, and logs one warning that names `OPENROUTER_API_KEY`.
- **AC-4** — Given an unknown provider value, when the server starts and a client searches, then it
  starts, returns keyword results, and logs one warning that names the accepted values.
- **AC-5** — Given OpenRouter rejects the request (HTTP 401, 402 or 403), when the server indexes,
  then it sends exactly one embedding request during that indexing run, and search returns keyword
  results. Given OpenRouter answers one batch with HTTP 500 or with fewer vectors than texts, then
  indexing completes and every section is still found by keyword.
- **AC-6** — Given an API key is configured, when embedding succeeds and when it is rejected with
  HTTP 401, then the key appears in no log line, MCP answer or REST response.
- **AC-7** — Given an index was built through OpenRouter, when the server restarts with unchanged
  documents and settings, then it sends no embedding request while indexing; when the model setting
  changed, it embeds all sections again.
- **AC-8** — Given `docker-compose.yml`, when `EMBEDDINGS_PROVIDER`, `EMBEDDINGS_MODEL` and
  `OPENROUTER_API_KEY` are set in `.env`, then the kb-server container receives them; and
  `.env.example` lists all three, with the key empty.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server; docs-check through `impacts` |
| Contracts (OpenAPI / Avro) | None. MCP tools and REST responses keep their shape |
| Data (tables, migrations) | None. The embedding cache gets one more file per model |
| Events / Kafka topics | None |
| Consumers (oms-ui, downstream) | None broken. **With `openrouter`, the text of all indexed pages and every search query are sent to OpenRouter and the model's host** |
| Knowledge base | `README.md`, `kb-server/README.md`, `.env.example`, `docker-compose.yml`. Follow-up in oms: `oms-knowledge-base/tools/knowledge-server.md` lists the server's settings |

## Open Questions

- [resolved] Which default model? → assumption: `baai/bge-m3`. The current `mxbai-embed-large` is not
  offered by OpenRouter. `bge-m3` takes 8,194 tokens, so the longest sections (6,000 characters) fit,
  needs no prefixes, and costs $0.01 per million tokens (OpenRouter's model list, 2026-12-29). It is
  one setting to change.
- [resolved] May page text go to OpenRouter? → yes for this computer, because the goal asks for it.
  Nothing is sent unless `openrouter` and a key are both set.
- [resolved] Data collection → assumption: `deny` by default. If no host of the model qualifies,
  requests fail and search stays keyword only; the setting can then be changed to `allow`.
- [resolved] How is it proven without a key? → by tests against a stub server. A run against the real
  OpenRouter needs the requester's key; if it is not in `.env` by the verify stage, that run is
  recorded as not done.
