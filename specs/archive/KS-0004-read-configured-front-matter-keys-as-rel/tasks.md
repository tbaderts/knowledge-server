# Tasks — KS-0004: Read configured front matter keys as relations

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

- [x] **T-1** Add `RelationProperties` (cleaned list of keys), test first (AC-7)
  - files: kb-server/src/test/java/io/kbserver/docs/RelationPropertiesTest.java, kb-server/src/main/java/io/kbserver/docs/RelationProperties.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.RelationPropertiesTest'` passes
- [x] **T-2** Read configured keys as relations when the graph is built, unit tests first (AC-4, AC-5)
  - files: kb-server/src/test/java/io/kbserver/docs/ConceptRelationsTest.java, kb-server/src/main/java/io/kbserver/docs/ConceptRelations.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.docs.ConceptRelationsTest'` passes with the two new `configuredKey…` tests
- [x] **T-3** Prove the relations through the tools, scoped search and REST, and that nothing changes without configuration (AC-1, AC-2, AC-3, AC-5, AC-6)
  - files: kb-server/src/test/java/io/kbserver/kb/RelationKeysTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.RelationKeysTest' --tests 'io.kbserver.kb.KnowledgeBaseToolsTest' --tests 'io.kbserver.kb.RelatedKnowledgeToolTest'` passes
- [x] **T-4** Bind the property in the Spring context and pass it through Docker Compose (AC-7, AC-3)
  - files: kb-server/src/test/java/io/kbserver/RelationKeysContextTest.java, kb-server/src/test/resources/relation-keys/group.md, kb-server/src/test/resources/relation-keys/thing.md, kb-server/src/main/resources/application.yml, docker-compose.yml, .env.example
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.RelationKeysContextTest' --tests 'io.kbserver.KbServerApplicationTests'` passes and `grep -c KB_RELATION_KEYS docker-compose.yml .env.example` shows both files
- [x] **T-5** Document the setting
  - files: README.md, kb-server/README.md, kb-server/docs/ARCHITECTURE.md
  - verify: `grep -l "relations.keys\|KB_RELATION_KEYS" README.md kb-server/README.md kb-server/docs/ARCHITECTURE.md` lists all three files
- [x] **T-7** Review fixes: exact baseline test for the sample answers, context test with an empty value, AC-6 over HTTP, debug log for dropped entries, README `.env` example (AC-3, AC-6, AC-7)
  - files: kb-server/src/test/java/io/kbserver/kb/RelationKeysTest.java, kb-server/src/test/resources/relation-keys-baseline/, kb-server/src/test/java/io/kbserver/RelationKeysUnsetContextTest.java, kb-server/src/main/java/io/kbserver/docs/RelationProperties.java, README.md, kb-server/README.md
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.kb.RelationKeysTest' --tests 'io.kbserver.RelationKeysUnsetContextTest' --tests 'io.kbserver.RelationKeysContextTest'` passes
- [x] **T-6** Run spec verify
  - verify: `node specs/tools/spec.mjs verify KS-0004` exits 0


## Notes

- T-2 needs T-1; T-3 and T-4 need T-2.
- T-7 was added after the independent review (reopened from verify); T-6 is run again after it.
