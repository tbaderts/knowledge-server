# Tasks — KS-0015: Serve only documents inside the repository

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

- [x] **T-1** Write the failing unit tests: refused files and links in `DocumentRepositoryTest.Confinement`, link existence in `ConceptLinksTest` (AC-5, AC-6)
  - files: kb-server/src/test/java/io/kbserver/docs/DocumentRepositoryTest.java, kb-server/src/test/java/io/kbserver/docs/ConceptLinksTest.java
  - verify: `./gradlew test --tests '*DocumentRepositoryTest*' --tests '*ConceptLinksTest'` in kb-server fails only on the new tests for refused files; the AC-5 test for links inside a repository passes (the linked-folder test failed too, see Notes)
- [x] **T-2** Write the failing server tests in `RepositoryConfinementTest`, over MCP and REST (AC-1, AC-2, AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/RepositoryConfinementTest.java
  - verify: `./gradlew test --tests '*RepositoryConfinementTest'` in kb-server fails for each of the four tests, on assertions
- [x] **T-3** Add `confined`, `document` and `fileExists` to `DocumentRepository`, use them for reading and listing, and use `fileExists` in `ConceptLinks` (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6)
  - files: kb-server/src/main/java/io/kbserver/docs/DocumentRepository.java, kb-server/src/main/java/io/kbserver/docs/ConceptLinks.java
  - verify: `./gradlew test --tests '*RepositoryConfinementTest' --tests '*DocumentRepositoryTest*' --tests '*ConceptLinksTest'` in kb-server passes
- [x] **T-4** Describe in the README which files are served and how links are treated (AC-1, AC-3)
  - files: kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports 0 errors
- [x] **T-5** Run spec verify (AC-7)
  - files: none
  - verify: `node specs/tools/spec.mjs verify KS-0015` exits 0
- [x] **T-6** Address the review: log a document name linked to another kind of file, make the README exact, and test a re-pointed repository folder and a listed resource replaced by an outside link (AC-2, AC-3, AC-5)
  - files: kb-server/src/main/java/io/kbserver/docs/DocumentRepository.java, kb-server/README.md, kb-server/src/test/java/io/kbserver/docs/DocumentRepositoryTest.java, kb-server/src/test/java/io/kbserver/RepositoryConfinementTest.java
  - verify: `node specs/tools/spec.mjs verify KS-0015` exits 0
- [x] **T-7** Show links to files that are not documents as plain text in the Links panel, test first (AC-8)
  - files: kb-explorer/src/components/LinksPanel.test.tsx, kb-explorer/src/components/LinksPanel.tsx, kb-explorer/src/okf/links.ts, kb-explorer/README.md
  - verify: `npm test`, `npm run lint` and `npx tsc -b` in kb-explorer pass, and `node specs/tools/spec.mjs verify KS-0015` exits 0

## Notes

- T-7 was added on the requester's decision after the verification found the panel's broken link.
- T-6 was added after the independent review. Its tests guard behaviour that T-3 already provides, so
  they passed at once.

- **AC-5, linked repository folder: the design assumed this already worked, and it did not.**
  `Files.walk` does not enter a start folder that is a symbolic link, so such a repository could be
  read by path but listed and indexed nothing. `aLinkedRepositoryFolderIsServed` failed before the
  change. The shared walk from the design now starts at the root's real path and maps the files back
  to the configured root. The approach and the acceptance criterion are unchanged.
- `confined` and `document` share a private helper, `realFile`, that returns the real path.
