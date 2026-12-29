# Tasks — KS-0017: Support OpenRouter embeddings next to Ollama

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
> - [ ] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.omslab.core…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Record the retrieval eval before the change (AC-1)
  - files: none (numbers go to Notes)
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.RetrievalEvalTest'` passes and its recall@5 and MRR are in Notes
- [x] **T-2** Add the provider settings and select the embedding model before the context starts (AC-1, AC-3, AC-4)
  - files: kb-server/src/main/java/io/kbserver/index/KnowledgeIndexProperties.java, EmbeddingProviderEnvironment.java, META-INF/spring.factories, application.yml, EmbeddingProviderEnvironmentTest.java
  - verify: `./gradlew test --tests 'io.kbserver.index.EmbeddingProviderEnvironmentTest'` passes
- [x] **T-3** Write the OpenRouter embedding client against a stub server (AC-2, AC-5)
  - files: OpenRouterEmbeddingModel.java, EmbeddingRejectedException.java, OpenRouterEmbeddingModelTest.java, StubHttpServer.java (public)
  - verify: `./gradlew test --tests 'io.kbserver.index.OpenRouterEmbeddingModelTest'` passes
- [x] **T-4** Make EmbeddingService provider-aware: model name, prefixes, end of a run, pause, cache (AC-5, AC-7)
  - files: EmbeddingService.java, IndexTestSupport.java, EmbeddingServiceTest.java
  - verify: `./gradlew test --tests 'io.kbserver.index.EmbeddingServiceTest'` passes
- [x] **T-5** Wire the OpenRouter model and prove each provider case in the running server (AC-1, AC-2, AC-3, AC-4, AC-6)
  - files: OpenRouterEmbeddingConfig.java, EmbeddingProviderOllamaTest.java, EmbeddingProviderOpenRouterTest.java, EmbeddingProviderOpenRouterKeyTest.java, EmbeddingProviderMissingKeyTest.java, EmbeddingProviderUnknownTest.java
  - verify: `./gradlew test --tests 'io.kbserver.index.EmbeddingProvider*'` passes
- [x] **T-6** Pass the settings through Docker Compose and list them in .env.example (AC-8)
  - files: docker-compose.yml, .env.example, ComposeEmbeddingSettingsTest.java
  - verify: `./gradlew test --tests 'io.kbserver.ComposeEmbeddingSettingsTest'` passes
- [x] **T-7** Update both READMEs (AC-2, AC-3)
  - files: README.md, kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports no errors
- [x] **T-8** Enable OpenRouter in this computer's .env, without touching the key line (AC-8)
  - files: .env (git-ignored)
  - verify: `docker compose config` shows provider openrouter and embeddings enabled for kb-server
- [x] **T-9** Run the policy check
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

- T-1, before the change (sample repository, keyword search): 13 queries, recall@5 1.000, MRR 0.885.
