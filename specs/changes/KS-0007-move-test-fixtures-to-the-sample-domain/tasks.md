# Tasks — KS-0007: Move test fixtures to the sample domain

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

- [x] **T-1** Add the trading vocabulary check and its unit test to RepositoryNeutralityTest, skip the shared spec-engine skills; see the scan fail on today's fixtures (AC-1, AC-2)
  - files: kb-server/src/test/java/io/kbserver/RepositoryNeutralityTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.RepositoryNeutralityTest'` runs `vocabularyCheckFlagsTradingTermsOnly` green and `noOmsReferencesInRepository` red, listing the trading fixtures
- [x] **T-2** Move the kb-server docs fixtures to the sample domain: DocumentRepositoryTest, FrontMatterTest, OkfMetadataTest, MarkdownAnchorsTest (AC-1, AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/docs/DocumentRepositoryTest.java, kb-server/src/test/java/io/kbserver/docs/FrontMatterTest.java, kb-server/src/test/java/io/kbserver/docs/OkfMetadataTest.java, kb-server/src/test/java/io/kbserver/docs/MarkdownAnchorsTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.*'` passes with the baseline counts (DocumentRepositoryTest 25, FrontMatterTest 5, OkfMetadataTest 11, MarkdownAnchorsTest 2)
- [x] **T-3** Move the kb-server index and tool fixtures to the sample domain: SectionChunkerTest, KnowledgeIndexServiceTest, KnowledgeBaseToolsTest, plus the SectionChunk Javadoc (AC-1, AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/index/SectionChunkerTest.java, kb-server/src/test/java/io/kbserver/index/KnowledgeIndexServiceTest.java, kb-server/src/test/java/io/kbserver/kb/KnowledgeBaseToolsTest.java, kb-server/src/main/java/io/kbserver/index/SectionChunk.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.*' --tests 'io.kbserver.kb.*'` passes with the baseline counts (SectionChunkerTest 8, KnowledgeIndexServiceTest 13, KnowledgeBaseToolsTest 49 incl. nested)
- [x] **T-4** Move the kb-explorer logic fixtures to the sample domain: okf/fixtures.ts, header, search, searchSession, sidebar, links, api, styleRules and frontMatter tests, plus the links.ts comment (AC-1, AC-3, AC-4)
  - files: kb-explorer/src/okf/fixtures.ts, kb-explorer/src/okf/header.test.ts, kb-explorer/src/okf/search.test.ts, kb-explorer/src/okf/searchSession.test.ts, kb-explorer/src/okf/sidebar.test.ts, kb-explorer/src/okf/links.test.ts, kb-explorer/src/services/api.test.ts, kb-explorer/src/theme/styleRules.test.ts, kb-explorer/src/utils/frontMatter.test.ts, kb-explorer/src/okf/links.ts
  - verify: `cd kb-explorer && node --test "src/**/*.test.ts"` passes with 76 tests
- [x] **T-5** Move the kb-explorer component fixtures to the sample domain: App.test.tsx and DocumentViewer.test.tsx (AC-1, AC-3, AC-4)
  - files: kb-explorer/src/App.test.tsx, kb-explorer/src/components/DocumentViewer.test.tsx
  - verify: `cd kb-explorer && npm test` passes with 76 node:test and 31 Vitest tests
- [x] **T-6** Drop the foreign ticket id from cockpit.yaml and note the vocabulary check in specs/project.md (AC-1)
  - files: cockpit.yaml, specs/project.md
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.RepositoryNeutralityTest'` passes (both methods)
- [x] **T-7** Run both module suites and compare the counts with the baseline (AC-3)
  - files: (none)
  - verify: `cd kb-server && ./gradlew cleanTest check` passes with 226 tests and no class below its baseline; `cd kb-explorer && npm test` passes with 76 + 31
- [x] **T-8** Review the diff of every changed test file for kept assertions (AC-4)
  - files: (none)
  - verify: for each changed test file, `git diff` shows no removed assertion without its renamed counterpart; the result is recorded in verification.md
- [x] **T-9** Run spec verify (AC-3)
  - files: (none)
  - verify: `node specs/tools/spec.mjs verify KS-0007` exits 0

## Notes

- Baseline counts (before T-1): kb-server 225 tests; kb-explorer 76 node:test + 31 Vitest. T-1 adds one test, so kb-server should end at 226.
- T-4/T-5: the replacement names were chosen to keep the sort order the tests assert (Book Returns, Self-service Kiosks, Checkout instead of the design's first draft of Returns Processing, Inter-library Loans, Renewal). The design's mapping table was updated to match. Trading names that the guard does not flag (`order-acceptance`, `/domain/order.md`, `order-query`, `OrderCreateCmd`, tag `fix`, `WORKING`) were moved too, because the goal is to move the fixtures, not only to pass the guard.
