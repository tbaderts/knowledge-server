# Tasks — KS-0002: Limit search to related documents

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
> 7. Full verification (`spec verify`)
>
> Format, which the gate parses:
>
> ```
> - [ ] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.example.oms…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Record the current answer of a search without relatedTo as a characterisation test, and the retrieval eval baseline, against the unchanged code (AC-8, AC-9)
  - files: kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java, specs/changes/KS-0002-limit-search-to-related-documents/tasks.md
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.KnowledgeBaseToolsTest' --tests 'io.kbserver.index.RetrievalEvalTest'` passes with the new test `searchWithoutRelatedToIsUnchanged`, before any production change, and recall@5 and MRR are written under Notes
- [x] **T-2** Restrict a search to a set of document paths in `KnowledgeIndexService`, test first (AC-1, AC-5)
  - files: kb-server/src/test/java/io/kbserver/index/KnowledgeIndexServiceTest.java, kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.KnowledgeIndexServiceTest'` passes including `pathsRestrictTheSearch`
- [x] **T-3** Add `relatedTo` and `relatedDepth` to `searchKnowledgeBase`: scope from the relations, scope line, unknown and ambiguous answers; tests first (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7, AC-8)
  - files: kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java, kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.KnowledgeBaseToolsTest'` passes with every `RelatedSearch` method named in the design's Test Strategy and the unchanged `searchWithoutRelatedToIsUnchanged`
- [x] **T-4** Prove the parameters in the Spring context over the sample repository and re-run the eval (AC-1, AC-9)
  - files: kb-server/src/test/java/io/kbserver/KbServerApplicationTests.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.KbServerApplicationTests' --tests 'io.kbserver.index.RetrievalEvalTest'` passes and the eval numbers are not below the T-1 baseline
- [x] **T-5** Update the documentation: root README, kb-server README and ARCHITECTURE.md (AC-6)
  - files: README.md, kb-server/README.md, kb-server/docs/ARCHITECTURE.md
  - verify: `grep -l relatedTo README.md kb-server/README.md kb-server/docs/ARCHITECTURE.md` lists all three files
- [x] **T-7** Review fixes: prove the restriction for the semantic and hybrid retrievers and before the candidate window; scope-line wording; unresolved-only and deprecated neighbours; optional parameters in the schema (AC-1, AC-5, AC-6)
  - files: kb-server/src/test/java/io/kbserver/index/ScopedSearchTest.java, kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java, kb-server/src/test/java/io/kbserver/KbServerApplicationTests.java, kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.ScopedSearchTest' --tests 'io.kbserver.kb.KnowledgeBaseToolsTest' --tests 'io.kbserver.KbServerApplicationTests'` passes
- [x] **T-6** Run spec verify (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7, AC-8, AC-9)
  - files: specs/changes/KS-0002-limit-search-to-related-documents/evidence/last-run.json
  - verify: `node specs/tools/spec.mjs verify KS-0002` exits 0

## Notes

- T-1 runs against the unchanged code; nothing under `kb-server/src/main` is edited before it is ticked.
- T-1 baseline before the change (2026-12-03, BM25 only, sample repository): 13 queries, recall@5 1.000, MRR 0.885, floors 1.0 / 0.8.
- T-4 after the change: 13 queries, recall@5 1.000, MRR 0.885 (same as the T-1 baseline).
- T-7 was added after the independent review (reopened from verify); T-6 is run again after it.
