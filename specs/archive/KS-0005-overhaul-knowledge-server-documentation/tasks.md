# Tasks — KS-0005: Overhaul knowledge-server documentation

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

- [x] **T-1** Write the docs-check fixture tests and the valid fixture tree, failing (AC-1, AC-2, AC-3, AC-4, AC-5, AC-7, AC-8)
  - files: tools/docs-check/package.json, tools/docs-check/test/docs-check.test.mjs, tools/docs-check/test/fixtures/valid/**
  - verify: `npm --prefix tools/docs-check test` runs and fails because `docs-check.mjs` does not exist yet
- [x] **T-2** Implement `tools/docs-check/docs-check.mjs` and its config, rules MISSING, SECTIONS, COMPONENT-LINKS, SVG-COUNT, SVG-RULES, LINKS, RETIRED, TOOLS, PORT (AC-1, AC-2, AC-3, AC-4, AC-5, AC-7, AC-8)
  - files: tools/docs-check/docs-check.mjs, tools/docs-check/docs-check.config.json
  - verify: `node --test tools/docs-check/test/docs-check.test.mjs` passes
- [x] **T-3** Write the repository test (repo passes docs-check, ARCHITECTURE.md gone, CI workflow runs docs-check), failing on today's docs (AC-1, AC-2, AC-6, AC-10)
  - files: tools/docs-check/test/repo.test.mjs
  - verify: `node --test tools/docs-check/test/repo.test.mjs` fails, and `node tools/docs-check/docs-check.mjs` exits 1 listing SECTIONS, SVG-COUNT and TOOLS findings
- [x] **T-4** Draw the root diagrams architecture.svg and request-flow.svg (AC-1, AC-3)
  - files: .github/readme/architecture.svg, .github/readme/request-flow.svg
  - verify: `node -e "import('./tools/docs-check/docs-check.mjs').then(m=>{for(const f of ['.github/readme/architecture.svg','.github/readme/request-flow.svg']){const p=m.svgProblems(require('fs').readFileSync(f,'utf8'));if(p.length){console.log(f,p);process.exit(1)}}})"` exits 0
- [x] **T-5** Draw the component diagrams kb-server-architecture.svg, retrieval-pipeline.svg and kb-explorer-architecture.svg (AC-2, AC-3)
  - files: kb-server/docs/images/kb-server-architecture.svg, kb-server/docs/images/retrieval-pipeline.svg, kb-explorer/docs/images/kb-explorer-architecture.svg
  - verify: the same svgProblems check over the three files exits 0
- [x] **T-6** Rewrite kb-server/README.md with the ARCHITECTURE.md content folded in, all five tools and the At a glance port (AC-2, AC-8)
  - files: kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports no finding on kb-server/README.md
- [x] **T-7** Delete kb-server/docs/ARCHITECTURE.md (AC-6)
  - files: kb-server/docs/ARCHITECTURE.md
  - verify: `test ! -e kb-server/docs/ARCHITECTURE.md` and `grep -rl ARCHITECTURE.md README.md kb-server/README.md kb-explorer/README.md specs/project.md` finds nothing
- [x] **T-8** Rewrite kb-explorer/README.md (AC-2)
  - files: kb-explorer/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports no finding on kb-explorer/README.md
- [x] **T-9** Rewrite the root README.md without the migration note (AC-1, AC-4, AC-7, AC-8)
  - files: README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports no finding on README.md
- [x] **T-10** Remove the migration leftovers: the searchOrders smoke-test check (assert all five tools instead) and the "migrated from" exemption in RepositoryNeutralityTest, exempting the docs-check config (AC-7, AC-9)
  - files: scripts/compose-smoke-test.ps1, kb-server/src/test/java/io/kbserver/RepositoryNeutralityTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.RepositoryNeutralityTest'` passes
- [x] **T-11** Update specs/project.md and write tools/docs-check/README.md; fix any remaining link or retired-term finding (AC-4, AC-7)
  - files: specs/project.md, tools/docs-check/README.md, .env.example, docker-compose.yml
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-12** Add the GitHub Actions workflow running docs-check and its tests (AC-10)
  - files: .github/workflows/docs.yml
  - verify: `npm --prefix tools/docs-check test` passes (incl. the CI workflow test in repo.test.mjs)
- [x] **T-13** Render each SVG to PNG with headless Chrome into the ticket's renders/ folder for visual review (AC-3)
  - files: specs/changes/KS-0005-overhaul-knowledge-server-documentation/renders/*.png
  - verify: one non-empty PNG exists per SVG (5 files)
- [x] **T-14** Run the module suites (AC-9)
  - files: (none)
  - verify: `cd kb-server && ./gradlew check` and `cd kb-explorer && npm test` pass
- [x] **T-15** Run spec verify
  - files: (none)
  - verify: `node specs/tools/spec.mjs verify KS-0005` exits 0

## Notes

- T-1 to T-3 come first so the README rewrites are driven by failing checks (P-05).
- The SVGs (T-4, T-5) come before the READMEs that embed them, so LINKS and SVG-COUNT pass as each README lands.
