# Tasks — KS-0009: Remove the unused MCP transport setting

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

- [x] **T-1** Write StdioTransportTest and TransportProfilesTest; see them fail on today's configuration (AC-1, AC-2, AC-3)
  - files: kb-server/src/test/java/io/kbserver/StdioTransportTest.java, kb-server/src/test/java/io/kbserver/TransportProfilesTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.StdioTransportTest' --tests 'io.kbserver.TransportProfilesTest'` fails: no stdio answer, stdio not true by default, mcp.transport/MCP_TRANSPORT found
- [x] **T-2** Enable stdio in the default profile, disable it in local, dev and test, remove mcp.transport (AC-1, AC-2, AC-3)
  - files: kb-server/src/main/resources/application.yml, kb-server/src/main/resources/application-local.yml, kb-server/src/main/resources/application-dev.yml, kb-server/src/test/resources/application-test.yml
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.StdioTransportTest' --tests 'io.kbserver.TransportProfilesTest.profilesChooseTheTransport'` passes
- [x] **T-3** Remove MCP_TRANSPORT from run-server.sh and run-server.ps1 and update their comments (AC-3, AC-4)
  - files: kb-server/run-server.sh, kb-server/run-server.ps1
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.TransportProfilesTest'` passes
- [x] **T-4** Update the kb-server README (Profiles, Run) (AC-4)
  - files: kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports 0 errors
- [x] **T-5** Run the full suite and spec verify (AC-5)
  - files: (none)
  - verify: `cd kb-server && ./gradlew cleanTest` then `node specs/tools/spec.mjs verify KS-0009` exits 0, with 229 earlier tests plus the new ones

## Notes

- Baseline before T-1: kb-server 229 tests (after KS-0008).
