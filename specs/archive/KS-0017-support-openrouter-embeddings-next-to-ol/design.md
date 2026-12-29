# Design — KS-0017: Support OpenRouter embeddings next to Ollama

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- `kb-server/src/main/java/io/kbserver/index/EmbeddingService.java` is the only user of Spring AI's
  `EmbeddingModel`. It takes it as `ObjectProvider<EmbeddingModel>`, adds the query or document
  prefix, sends batches of 16, caches vectors on disk by model, prefix and text, and leaves a chunk
  without a vector when its batch fails. A missing model means keyword search only.
- The model bean comes from Spring AI's `OllamaEmbeddingAutoConfiguration`, which is active when
  `spring.ai.model.embedding` is `ollama` or missing. The model name is read from
  `spring.ai.ollama.embedding.options.model`.
- `KnowledgeIndexService.rebuild()` runs at startup, sends all batches one after the other and only
  then publishes the index.
- `application.yml` sets `query-prefix` to the instruction of `mxbai-embed-large`.
- **Closest example:** the chat provider choice of KS-0013. `ChatProviderEnvironment` turns
  `knowledge.chat.provider` into Spring AI's `spring.ai.model.chat`, and selects `none` when the key
  is missing or the provider unknown. Its tests use `StubHttpServer`.
- **OpenRouter's API** (its documentation, read 2026-12-29): `POST https://openrouter.ai/api/v1/embeddings`,
  `Authorization: Bearer <key>`, body `model`, `input` (list of texts), `encoding_format`,
  `provider.data_collection`; answer `data[].index` and `data[].embedding`. Errors include 400, 401,
  402, 404, 429 and 529. No limit on texts per request is stated.

## Approach

```mermaid
flowchart LR
  env[".env / environment"] --> pe["EmbeddingProviderEnvironment<br/>selects spring.ai.model.embedding"]
  pe -->|ollama| o["Spring AI OllamaEmbeddingModel"]
  pe -->|openrouter| r["OpenRouterEmbeddingModel"]
  pe -->|none| n["no model: keyword search"]
  o --> s["EmbeddingService"]
  r --> s
  s --> i["KnowledgeIndexService"]
```

All classes are in `io.kbserver.index`.

1. **`KnowledgeIndexProperties.Embeddings`** gets:
   - `provider` (default `ollama`);
   - `model` (default empty: the provider's default);
   - `openrouter.base-url` (`https://openrouter.ai/api/v1`), `openrouter.api-key` (excluded from
     `toString`), `openrouter.data-collection` (`deny`);
   - `queryPrefix` with default `null`, which means the provider's default: the mxbai instruction for
     `ollama`, none for `openrouter`. A configured value, also an empty one, always wins.
     `application.yml` no longer sets it; the text moves to a Java constant, so Ollama behaves as before.
2. **`EmbeddingProviderEnvironment`** (new, sibling of `ChatProviderEnvironment`, registered in
   `META-INF/spring.factories`) sets `spring.ai.model.embedding`, unless the deployment set it:
   `ollama`; `openrouter` when the key is not blank; else `none`. With `ollama` and a non-empty
   `model` it also sets `spring.ai.ollama.embedding.options.model`, so `EMBEDDINGS_MODEL` works for
   both providers.
3. **`OpenRouterEmbeddingModel`** (new) implements `EmbeddingModel` with Spring's `RestClient` on the
   JDK HTTP client (connect timeout 10 s, read timeout 30 s, no redirects). It orders the vectors by
   `index` and throws when their number differs from the texts, when one is empty, or when an answer
   with status 200 carries an `error`. HTTP 401, 402, 403 and 404 (OpenRouter's answer for an unknown
   model or when no host fits the data policy) become `EmbeddingRejectedException`. Messages carry the
   status and a hint, never the response body or the headers.
4. **`OpenRouterEmbeddingConfig`** (new) creates that bean when `spring.ai.model.embedding` is
   `openrouter`.
5. **`EmbeddingService`**:
   - takes the model name from the provider (`openrouter`: `model` or `baai/bge-m3`; `ollama`: as today);
   - logs one warning at startup when embeddings are enabled and the provider is unknown or its key is
     missing;
   - stops embedding for the run after an `EmbeddingRejectedException`, or after three failed batches
     in a row; the remaining sections are keyword only;
   - clears the five-minute pause after a batch that succeeds, so that one failed batch does not turn
     off semantic queries;
   - names the provider in its warnings instead of always asking about Ollama.
6. **`docker-compose.yml`** passes `EMBEDDINGS_PROVIDER`, `EMBEDDINGS_MODEL`, `OPENROUTER_API_KEY` and
   `OPENROUTER_DATA_COLLECTION`; `.env.example` documents them.
7. **This computer's `.env`**: `EMBEDDINGS_ENABLED=true` and an updated comment. The key line is not
   touched.

## Contract Changes

None — no MCP tool, resource or REST shape changes. New configuration, all optional:

```yaml
knowledge:
  index:
    embeddings:
      provider: ollama            # ollama | openrouter
      model: ""                   # empty: mxbai-embed-large or baai/bge-m3
      # query-prefix:             # unset: the provider's default
      openrouter:
        base-url: https://openrouter.ai/api/v1
        api-key: ${OPENROUTER_API_KEY:}
        data-collection: deny     # deny | allow
```

`provider`, `model` and `data-collection` have the environment forms
`KNOWLEDGE_INDEX_EMBEDDINGS_PROVIDER`, `KNOWLEDGE_INDEX_EMBEDDINGS_MODEL` and
`KNOWLEDGE_INDEX_EMBEDDINGS_OPENROUTER_DATA_COLLECTION`.

## Data & Persistence

The cache format does not change. Each model has its own cache file and the key contains the model
name, so a new model embeds again and the Ollama cache stays valid.

## Events & Messaging

None — the server has no messaging.

## Domain, State & Orchestration

| Situation | Behaviour |
|---|---|
| No key, or unknown provider | No model bean, no request, one warning, keyword search |
| 401, 402, 403, 404 | One request, one warning, the run ends, keyword search |
| Other failure of a batch | Its sections have no vector; the next batch is tried; three in a row end the run |
| Failure of a query | That search is keyword only, then a pause of five minutes, as today |

## Alternatives & Decisions

- **Small own client, no new dependency.** Alternative: `spring-ai-starter-model-openai` pointed at
  OpenRouter. Rejected: it brings a further SDK and auto-configurations for chat, images and audio that
  would each have to be switched off, to make one request that needs an OpenRouter-only field
  (`provider`). `RestClient` is already on the classpath.
- **One provider setting, resolved before the context starts**, as for chat. Alternative: both models
  as beans and a choice at run time. Rejected: an Ollama bean would exist where there is no Ollama.
- **The key stays outside `spring.ai.*`**, because no Spring AI auto-configuration uses it.
- **Three failed batches in a row end the run, for both providers.** Without a limit, an outage with
  30 s timeouts would delay the index by about an hour for 1,750 sections, and search returns nothing
  until the index is built. For Ollama this is a small change: today it tries every batch.
- **No retry of a failed batch.** A restart embeds only what is missing. Retries can be added if rate
  limits turn out to matter.
- **404 counts as rejected**, next to the 401, 402 and 403 of AC-5, because it will not change within
  a run.

- **Changed during verification (code review):**
  - The default query prefix belongs to the model, not to the provider: the mxbai instruction for
    `mxbai-embed-large`, none for others, because `EMBEDDINGS_MODEL` can now name another Ollama model.
    The default setup sends the same texts as before. Compose passes the two prefix settings on.
  - `EmbeddingService` takes the provider from the model that exists, so that a selection through
    `spring.ai.model.embedding` cannot store vectors under another model's name.
  - Texts that OpenRouter refuses (HTTP 400, 413, 422) lose only their own vectors: the batch is sent
    again text by text, and they do not pause queries.
  - Every vector that arrives is kept. A batch counts as failed only when it brought none, whatever the
    reason; three of those in a row end the run.
  - A deployment that selects `openrouter` through `spring.ai.model.embedding` without a key gets `none`.
  - A cached vector of more than 1024 dimensions, from an earlier version, counts as missing.
  - A vector that Lucene cannot hold (more than 1024 dimensions, zero, not a number, another length) is
    refused before it is cached or indexed, because it would make the whole index fail.

## Risks & Mitigations

- **Page text leaves the machine.** Only with `openrouter` and a key set; `deny` by default; both
  READMEs and `.env.example` say so.
- **The key leaks into a log.** It is in one header only; messages never carry headers or bodies;
  the property is excluded from `toString`; a test searches log and answers for it.
- **First start is slow.** About 110 requests in sequence for 1,750 sections, and search has no
  results until they are done, as with Ollama today. The cache avoids it afterwards. Documented.
- **OpenRouter behaves differently from its documentation.** The tests use a stub. A run with the
  real key at the verify stage covers it, if the key is there; otherwise it is recorded as not done.
- **The Ollama prefix default moves from YAML to Java.** AC-1's test asserts the text that is sent.

## Test Strategy

`StubHttpServer` becomes public so that `io.kbserver.index` can use it. The context tests turn
embeddings on over the sample repository with a temporary cache directory.

| AC | Level (unit / web-mvc / integration / e2e) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | context | EmbeddingProviderOllamaTest#defaultProviderAsksOllama | Requests reach the Ollama stub with `mxbai-embed-large` and the mxbai query instruction; the OpenRouter stub gets none |
| AC-1 | unit | EmbeddingProviderEnvironmentTest#selectsTheEmbeddingModel | Provider and key → `ollama`, `openrouter` or `none`; an explicit selector is kept; `model` reaches Ollama |
| AC-2 | context | EmbeddingProviderOpenRouterTest#searchIsHybridThroughOpenRouter | Bearer key, model, `deny`, texts without prefix; hybrid mode and a semantic rank in `searchKnowledgeBase` |
| AC-2 | unit | OpenRouterEmbeddingModelTest#sendsTheConfiguredModelAndDataCollection | Other values are sent; vectors are ordered by `index` |
| AC-3 | context | EmbeddingProviderMissingKeyTest#startsWithKeywordSearch | No request, keyword mode with hits, one warning naming `OPENROUTER_API_KEY` |
| AC-4 | context | EmbeddingProviderUnknownTest#startsWithKeywordSearch | Keyword mode with hits, one warning naming `ollama` and `openrouter` |
| AC-5 | unit | EmbeddingServiceTest#aRejectionEndsTheRun, #aFailedBatchLeavesOnlyItsSectionsWithoutVectors, #threeFailuresInARowEndTheRun | One request on 401, 402, 403 and 404; 500 and too few vectors leave the others embedded; the sections are found by keyword |
| AC-6 | context | EmbeddingProviderOpenRouterKeyTest#keyNeverLeaks, EmbeddingProviderOpenRouterTest#keyNeverLeaks | A stub that echoes the key in its 401 body, and a successful run: no key in log, MCP answer or REST response |
| AC-7 | unit | EmbeddingServiceTest#aRestartUsesTheCache, #anotherModelEmbedsAgain | No request with the same settings; all texts again with another model |
| AC-8 | unit | ComposeEmbeddingSettingsTest#composePassesTheSettings, #envExampleListsThem | `docker-compose.yml` maps the variables; `.env.example` lists them with an empty key |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Only provider settings; tests use the sample repository |
| P-02 | Knowledge repositories are read-only and confined | comply | No new path input; the cache is written where it is today |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | No shape changes; settings are additive with today's defaults |
| P-04 | Retrieval changes are measured | comply | `RetrievalEvalTest` before and after on the sample; keyword ranking is not changed. With a key, also the hybrid result is recorded |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | See Test Strategy |
| P-06 | Simplicity and dependencies | comply | No new dependency |
| P-07 | Observability and errors | comply | SLF4J warnings with the cause; failures degrade to keyword search and the answer names its mode |
| P-08 | Documentation follows behaviour | comply | Both READMEs, `.env.example` and compose in this ticket; the oms page is a follow-up |

## Knowledge Base Updates

- `kb-server/README.md`: embeddings section, limits, prerequisites, configuration, model table.
- `README.md`: semantic search with OpenRouter, the environment variables and what is sent.
- `.env.example`: the new variables.
- Follow-up in oms: the settings table of `oms-knowledge-base/tools/knowledge-server.md`.
