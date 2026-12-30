# Tasks — KS-0019: Measure and tune search with embeddings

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

- [x] **T-1** Move the relatedTo scope from the MCP tool to `ConceptRelations.scope`, test first (AC-4)
  - files: kb-server/src/main/java/io/kbserver/docs/ConceptRelations.java, kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java, kb-server/src/test/java/io/kbserver/docs/ConceptRelationsTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.ConceptRelationsTest' --tests 'io.kbserver.kb.*'` passes
- [x] **T-2** Move the eval's measuring code to `RetrievalEval`, with figures per set and mode, everyday queries, relatedTo and `IndexStats.embeddedChunks`, test first (AC-1, AC-2, AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/index/RetrievalEval.java, kb-server/src/test/java/io/kbserver/index/RetrievalEvalReportTest.java, kb-server/src/test/java/io/kbserver/index/RetrievalEvalTest.java, kb-server/src/test/resources/retrieval-evals/golden-queries.yaml, kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.RetrievalEval*'` passes; keyword figures of the sample are recall@5 1.000 and MRR 0.885 as before
- [x] **T-3** Leave configured folders out of search, test first (AC-5)
  - files: kb-server/src/main/java/io/kbserver/docs/RepositoryProperties.java, kb-server/src/main/java/io/kbserver/docs/KnowledgeRepository.java, kb-server/src/main/java/io/kbserver/docs/DocumentRepository.java, kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java, kb-server/src/test/java/io/kbserver/index/SearchExcludeTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.SearchExcludeTest' --tests 'io.kbserver.docs.*'` passes
- [x] **T-4** Check the setting's values and pass it through Docker Compose, test first (AC-6)
  - files: kb-server/src/main/java/io/kbserver/docs/RepositoryProperties.java, kb-server/src/test/java/io/kbserver/docs/RepositoryPropertiesTest.java, kb-server/src/test/java/io/kbserver/ComposeRepositorySettingsTest.java, docker-compose.yml, .env.example
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.RepositoryPropertiesTest' --tests 'io.kbserver.ComposeRepositorySettingsTest'` passes
- [x] **T-5** Run the eval with a chosen provider through the application's own wiring (AC-2)
  - files: kb-server/src/test/java/io/kbserver/index/RetrievalEval.java, kb-server/src/test/java/io/kbserver/index/RetrievalEvalTest.java, kb-server/src/test/java/io/kbserver/index/RetrievalEvalReportTest.java, kb-server/build.gradle
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.RetrievalEval*'` passes, provider run against the stub included
- [x] **T-6** Write and fix the everyday set for the oms repository, then measure the baseline
  - files: specs/changes/KS-0019-measure-and-tune-search-with-embeddings/oms-queries.yaml, specs/changes/KS-0019-measure-and-tune-search-with-embeddings/measurements.md
  - verify: every expected page exists; `measurements.md` holds the checksum of the query file and the figures of all sets and modes
- [x] **T-7** Experiment (a): page title and heading path in the embedded text; measure, decide by the rule, keep or remove (AC-7)
  - files: kb-server/src/main/java/io/kbserver/index/SectionChunk.java, kb-server/src/main/java/io/kbserver/index/SectionChunker.java, kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java, kb-server/src/test/java/io/kbserver/index/
  - verify: `measurements.md` holds the figures, the per-query changes and the decision; the AC-7 test for the outcome passes
- [x] **T-8** Experiment (b): names and id in the indexed metadata, on top of the result of (a); measure, decide, keep or remove (AC-8)
  - files: kb-server/src/main/java/io/kbserver/index/SectionChunker.java, kb-server/src/test/java/io/kbserver/index/SectionChunkerTest.java
  - verify: `measurements.md` holds the figures, the per-query changes and the decision; the AC-8 test for the outcome passes
- [x] **T-9** Update the READMEs
  - files: README.md, kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-10** Run the policy check
  - files: none
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

