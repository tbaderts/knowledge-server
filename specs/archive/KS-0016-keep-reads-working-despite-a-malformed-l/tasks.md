# Tasks — KS-0016: Keep reads working despite a malformed link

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

- [x] **T-1** Write the failing unit tests: malformed targets, the plus sign, and a document whose links fail (AC-4, AC-5, AC-6)
  - files: kb-server/src/test/java/io/kbserver/docs/ConceptLinksTest.java
  - verify: `./gradlew test --tests '*ConceptLinksTest'` in kb-server fails only on the three new tests
- [x] **T-2** Write the failing server tests in `MalformedLinkTest`, over MCP and REST (AC-1, AC-2, AC-3)
  - files: kb-server/src/test/java/io/kbserver/MalformedLinkTest.java
  - verify: `./gradlew test --tests '*MalformedLinkTest'` in kb-server fails for each of the three tests
- [x] **T-3** Decode with `StringUtils.uriDecode` and keep malformed targets as broken links (AC-1, AC-2, AC-3, AC-4, AC-5)
  - files: kb-server/src/main/java/io/kbserver/docs/ConceptLinks.java
  - verify: `./gradlew test --tests '*MalformedLinkTest' --tests '*ConceptLinksTest'` in kb-server fails only on the test for AC-6
- [x] **T-4** Move the work for one document to `linksOf` and leave out a failing document with one warning (AC-6)
  - files: kb-server/src/main/java/io/kbserver/docs/ConceptLinks.java
  - verify: `./gradlew test --tests '*MalformedLinkTest' --tests '*ConceptLinksTest'` in kb-server passes
- [x] **T-5** Describe malformed links in the README (AC-2)
  - files: kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports 0 errors
- [x] **T-6** Run spec verify (AC-7)
  - files: none
  - verify: `node specs/tools/spec.mjs verify KS-0016` exits 0
- [x] **T-7** Address the review: keep malformed targets apart from paths, test first, and correct the class comments and README (AC-2, AC-3, AC-4)
  - files: kb-server/src/main/java/io/kbserver/docs/ConceptLinks.java, kb-server/src/test/java/io/kbserver/docs/ConceptLinksTest.java, kb-server/README.md
  - verify: `node specs/tools/spec.mjs verify KS-0016` exits 0

## Notes

- Implementation starts after KS-0015 is closed: both tickets change `ConceptLinks`.
