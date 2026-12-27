# Tasks — KS-0003: Show document relations in kb-explorer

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

- [x] **T-1** Add the relations endpoint: failing controller tests first, then the endpoint and its records (AC-1, AC-2, AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/api/KnowledgeApiControllerTest.java, kb-server/src/main/java/io/kbserver/api/KnowledgeApiController.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.api.KnowledgeApiControllerTest'` passes with the four `relationsEndpoint…` tests
- [x] **T-2** Add the `DocRelations` type, `kbApi.getRelations` and the pure grouping function, tests first (AC-5)
  - files: kb-explorer/src/types/index.ts, kb-explorer/src/services/api.ts, kb-explorer/src/services/api.test.ts, kb-explorer/src/okf/relations.ts, kb-explorer/src/okf/relations.test.ts
  - verify: `cd kb-explorer && node --test "src/services/api.test.ts" "src/okf/relations.test.ts"` passes
- [x] **T-3** Add `RelationsPanel` (outgoing grouped by name, unresolved targets, "Related from", nothing when empty), tests first (AC-5, AC-7, AC-8)
  - files: kb-explorer/src/components/RelationsPanel.tsx, kb-explorer/src/components/RelationsPanel.test.tsx
  - verify: `cd kb-explorer && node scripts/run-vitest.mjs src/components/RelationsPanel.test.tsx` passes
- [x] **T-4** Show the panel in the app and "Also known as" in the document header; app tests for opening a related document, names, and a failed request, tests first (AC-6, AC-8, AC-9)
  - files: kb-explorer/src/App.tsx, kb-explorer/src/components/DocumentHeader.tsx, kb-explorer/src/App.test.tsx, kb-explorer/src/components/DocumentViewer.test.tsx
  - verify: `cd kb-explorer && npm test` passes, including the three new app tests and the unchanged links test
- [x] **T-5** Document the endpoint and the panel
  - files: kb-server/README.md, kb-server/docs/ARCHITECTURE.md, kb-explorer/README.md
  - verify: `grep -l "documents/relations" kb-server/README.md kb-server/docs/ARCHITECTURE.md kb-explorer/README.md` lists all three files
- [x] **T-7** Review fixes: one relations request per document; names for documents without an OKF type; group labelling and truncation; server test for a missing title (AC-1, AC-5, AC-8)
  - files: kb-explorer/src/services/queries.ts, kb-explorer/src/components/RelationsPanel.tsx, kb-explorer/src/components/DocumentHeader.tsx, kb-explorer/src/App.test.tsx, kb-explorer/src/components/RelationsPanel.test.tsx, kb-server/src/test/java/io/kbserver/api/KnowledgeApiControllerTest.java, kb-server/src/main/java/io/kbserver/api/KnowledgeApiController.java
  - verify: `cd kb-explorer && npm test` and `cd kb-server && ./gradlew test --tests 'io.kbserver.api.KnowledgeApiControllerTest'` pass
- [x] **T-6** Run spec verify
  - verify: `node specs/tools/spec.mjs verify KS-0003` exits 0


## Notes

- T-1 is the server side and independent of T-2 to T-4; T-3 needs T-2, T-4 needs T-3.
- T-7 was added after the independent review (reopened from verify); T-6 is run again after it.
