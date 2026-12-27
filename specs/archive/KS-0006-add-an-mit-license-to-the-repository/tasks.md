# Tasks — KS-0006: Add an MIT license to the repository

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
> - [x] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.example.oms…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Write the failing docs-check tests for the LICENSE rule and the License section link, with the fixture LICENSE, README section and config keys (AC-1, AC-3, AC-4)
  - files: tools/docs-check/test/docs-check.test.mjs, tools/docs-check/test/fixtures/valid/LICENSE, tools/docs-check/test/fixtures/valid/README.md, tools/docs-check/test/fixtures/valid/docs-check.config.json
  - verify: `node --test tools/docs-check/test/docs-check.test.mjs` fails only in the new licence tests
- [x] **T-2** Implement sectionLinks and the LICENSE rule in docs-check.mjs (AC-1, AC-3, AC-4)
  - files: tools/docs-check/docs-check.mjs
  - verify: `node --test tools/docs-check/test/docs-check.test.mjs` passes
- [x] **T-3** Write the failing repository test for the package.json licence fields and add the licence keys to the real config (AC-1, AC-2, AC-3)
  - files: tools/docs-check/test/repo.test.mjs, tools/docs-check/docs-check.config.json
  - verify: `node --test tools/docs-check/test/repo.test.mjs` fails on the missing LICENSE, License section and license fields
- [x] **T-4** Add LICENSE, the README License section and the license fields (AC-1, AC-2, AC-3)
  - files: LICENSE, README.md, kb-explorer/package.json, kb-explorer/package-lock.json, tools/docs-check/package.json
  - verify: `node tools/docs-check/docs-check.mjs` exits 0 and `npm --prefix tools/docs-check test` passes
- [x] **T-5** Document the LICENSE rule and sectionLinks in tools/docs-check/README.md (AC-4)
  - files: tools/docs-check/README.md
  - verify: `grep -c "LICENSE" tools/docs-check/README.md` is at least 2 and `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-6** Run spec verify (AC-2)
  - files: (none)
  - verify: `node specs/tools/spec.mjs verify KS-0006` exits 0

## Notes

<!-- Optional: sequencing constraints, tasks added during implementation and why. -->
