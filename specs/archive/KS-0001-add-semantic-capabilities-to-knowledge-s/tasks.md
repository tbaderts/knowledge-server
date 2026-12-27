# Tasks — KS-0001: Add semantic capabilities to knowledge server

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

- [x] **T-1** Record the current whole-document read and overview answers as characterisation tests, passing against the unchanged code (AC-7, AC-8)
  - files: kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.KnowledgeBaseToolsTest'` passes with the new tests `readOfDocumentWithoutRelationsIsUnchanged` and `overviewWithoutTypeIsUnchanged`, before any production change
- [x] **T-2** Record the retrieval eval baseline (recall@5, MRR) before the change (AC-9)
  - files: specs/changes/KS-0001-add-semantic-capabilities-to-knowledge-s/tasks.md
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.RetrievalEvalTest'` passes and its recall@5 and MRR are written under Notes
- [x] **T-3** Write `ConceptRelationsTest` and implement `ConceptRelations`: entities, names, relation parsing, target resolution by path, id and name, outgoing and incoming, unresolved and malformed input (AC-1, AC-2, AC-5, AC-10)
  - files: kb-server/src/test/java/io/kbserver/docs/ConceptRelationsTest.java, kb-server/src/main/java/io/kbserver/docs/ConceptRelations.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.ConceptRelationsTest'` passes (`buildsOutgoingAndIncoming`, `resolvesTargetsByPathIdAndName`, `keepsUnresolvedTargetsAndIgnoresMalformedRelations`)
- [x] **T-4** Add entity lookup and the directed, depth-limited walk to `ConceptRelations`, tests first (AC-2, AC-4, AC-6)
  - files: kb-server/src/test/java/io/kbserver/docs/ConceptRelationsTest.java, kb-server/src/main/java/io/kbserver/docs/ConceptRelations.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.ConceptRelationsTest'` passes including `walkStopsOnCyclesAndListsEachDocumentOnce` and the lookup tests
- [x] **T-5** Invalidate the relation graph on index rebuild: `KnowledgeIndexService` takes `ConceptRelations`; update the test call sites (AC-5)
  - files: kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java, kb-server/src/test/java/io/kbserver/index/IndexTestSupport.java, kb-server/src/test/java/io/kbserver/api/KnowledgeApiControllerTest.java, kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.*' --tests 'io.kbserver.api.*' --tests 'io.kbserver.kb.*'` passes
- [x] **T-6** Write `RelatedKnowledgeToolTest` and implement the `getRelatedKnowledge` tool: listing, entity by path, id or name, filters, depth, unresolved targets, unknown and ambiguous entities, arbitrary relation names (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-10)
  - files: kb-server/src/test/java/io/kbserver/kb/RelatedKnowledgeToolTest.java, kb-server/src/main/java/io/kbserver/kb/RelatedKnowledgeTool.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.RelatedKnowledgeToolTest'` passes with every method named in the design's Test Strategy
- [x] **T-7** Show names and relations in whole-document reads, test first (AC-7, AC-5)
  - files: kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java, kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.KnowledgeBaseToolsTest'` passes including `wholeDocumentShowsNamesAndRelations`, `documentWithMalformedRelationsIsStillServed` and the unchanged `readOfDocumentWithoutRelationsIsUnchanged`
- [x] **T-8** Add the `type` filter to `getKnowledgeBaseOverview`, test first (AC-8)
  - files: kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java, kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.KnowledgeBaseToolsTest'` passes including `overviewFiltersByType`, `overviewWithUnknownTypeListsKnownTypes` and the unchanged `overviewWithoutTypeIsUnchanged`
- [x] **T-9** Register the tool in `McpToolsConfig`, add ids, names and relations to the sample repository, and prove it in the Spring context (AC-5, AC-9)
  - files: kb-server/src/main/java/io/kbserver/kb/McpToolsConfig.java, kb-server/src/test/java/io/kbserver/KbServerApplicationTests.java, examples/sample-knowledge/concepts/loan-lifecycle.md, examples/sample-knowledge/concepts/late-fees.md, examples/sample-knowledge/concepts/reservations.md, examples/sample-knowledge/concepts/catalogue.md, examples/sample-knowledge/concepts/membership.md, examples/sample-knowledge/guides/renewals.md, examples/sample-knowledge/decisions/ADR-001-event-log-for-loans.md, examples/sample-knowledge/decisions/ADR-002-catalogue-search-engine.md, examples/sample-knowledge/log.md
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.KbServerApplicationTests' --tests 'io.kbserver.index.RetrievalEvalTest'` passes including `relationToolIsRegisteredAndAnswers`, and the eval numbers are not below the T-2 baseline
- [x] **T-10** Update the documentation: root README, kb-server README and ARCHITECTURE.md (AC-10)
  - files: README.md, kb-server/README.md, kb-server/docs/ARCHITECTURE.md
  - verify: `grep -l getRelatedKnowledge README.md kb-server/README.md kb-server/docs/ARCHITECTURE.md` lists all three files and `cd kb-server && ./gradlew test --tests 'io.kbserver.RepositoryNeutralityTest'` passes
- [x] **T-11** Run spec verify (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7, AC-8, AC-9, AC-10)
  - files: specs/changes/KS-0001-add-semantic-capabilities-to-knowledge-s/evidence/last-run.json
  - verify: `node specs/tools/spec.mjs verify KS-0001` exits 0

## Notes

- T-1 and T-2 run against the unchanged code; nothing under `kb-server/src/main` is edited before both are ticked.
- T-2 baseline before the change (2026-12-03, BM25 only, sample repository): 13 queries, recall@5 1.000, MRR 0.885, floors 1.0 / 0.8.
- T-9 after the change: 13 queries, recall@5 1.000, MRR 0.885 (same as the T-2 baseline).
- T-10 also changed `kb-server/src/test/java/io/kbserver/RepositoryNeutralityTest.java`: the test failed before this ticket on files under `specs/`; the requester decided on 2026-12-03 that it skips the top-level `specs/` folder (ticket log).
