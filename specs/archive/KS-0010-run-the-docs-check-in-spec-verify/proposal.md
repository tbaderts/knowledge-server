# Proposal — KS-0010: Run the docs check in spec verify

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

KS-0005 added `tools/docs-check`: it checks the READMEs, the diagrams, links, retired terms, and the
MCP tool list and ports against the code. CI runs it (`.github/workflows/docs.yml`). `spec verify`,
the command that records a ticket's evidence, does not: it runs only `./gradlew check` (kb-server)
and `npm test` (kb-explorer), the `verify` commands of the modules in `specs/config.json`.

So a ticket can reach `done` with the documentation broken. Policy P-08 (docs follow behaviour)
then rests on the agent remembering to run docs-check by hand. KS-0005 to KS-0009 each ran it by
hand and quoted the output in `verification.md`. Nothing records that output as evidence, and
nothing stops a ticket that forgets it.

There is also a catch. The docs-check rule `COMPONENT-LINKS` requires the root README's Components
section to link every module in `specs/config.json`, as a folder named like the module. A module
for the docs check, with its code in `tools/docs-check`, would fail that rule at once. The rule has
to understand a module's `cwd` first.

## What Changes

- `spec verify` for a ticket in kb-server or kb-explorer also runs the documentation check and its
  tests, and records them in `evidence/last-run.json` like the other commands. A documentation
  error makes the run fail, so the verify gate refuses the ticket.
- `specs/config.json` gets a module `docs-check` (`cwd: tools/docs-check`) with
  `verify: ["node docs-check.mjs --root ../..", "npm test"]`. kb-server and kb-explorer list it in
  `impacts`, the existing mechanism that verifies dependent modules together. **A human makes this
  edit:** agents may not edit `specs/config.json`.
- The docs-check rule `COMPONENT-LINKS` accepts a link to a module's `cwd` folder as well as to its
  name. The root README already links `tools/docs-check/`.
- A docs-check repository test pins the configuration, so removing the module or the `impacts`
  entry fails the docs-check tests.
- The docs say that `spec verify` runs the documentation check: `specs/project.md`, the root README
  (Development), and `tools/docs-check/README.md`.

## Scope

### In scope

- The `COMPONENT-LINKS` change, with fixture tests.
- The repository test that pins the docs-check module and the `impacts` entries.
- The `specs/config.json` change, applied by a human from the exact text in design.md.
- The documentation updates.

### Out of scope

- Changes to the spec engine (`specs/tools`), such as fingerprinting the whole repository for docs
  modules.
- New docs-check rules.
- CI: `.github/workflows/docs.yml` keeps running the check as it does.

## Acceptance Criteria

<!-- One criterion per bullet, numbered AC-1, AC-2, …, in the form
       - **AC-n** — Given <context>, when <action>, then <observable outcome>.
     Rules:
       * Objectively testable by an automated test, with no judgement needed.
       * Observable from outside the unit (API response, persisted state, event in order_events,
         message on a topic, metric, log line), not "the code uses X".
       * Cover the unhappy paths: invalid input, illegal state transition, duplicate delivery,
         concurrency conflict, where relevant.
       * Include non-functional criteria (latency, throughput, observability) when the change
         affects them, with a number and how it is measured. -->

- **AC-1** — Given `specs/config.json`, when the docs-check tests run, then they pass only if a
  `docs-check` module exists with `cwd` `tools/docs-check` and the verify commands
  `node docs-check.mjs --root ../..` and `npm test`, and both `kb-server` and `kb-explorer` list it in
  `impacts`. A test proves that each of those removals is reported.
- **AC-2** — Given the configuration of AC-1, when `spec verify KS-0010` runs (module kb-server),
  then `evidence/last-run.json` lists the two docs-check commands with module `docs-check` and
  exit code 0, next to `./gradlew check`.
- **AC-3** — Given a documentation error (a broken relative link in a README), when `spec verify`
  runs, then the docs-check command exits non-zero, the run's `result` is `fail`, and `spec verify`
  exits 1. The error is removed afterwards and the run is repeated green.
- **AC-4** — Given a module whose `cwd` differs from its name, when `COMPONENT-LINKS` runs, then a
  root README Components section linking the `cwd` folder passes, and one linking neither the name
  nor the `cwd` reports the module. Fixture tests prove both, and that a module without `cwd` is
  checked as before.
- **AC-5** — Given the change, when the documentation is read, then `specs/project.md`, the root
  README Development section and `tools/docs-check/README.md` say that `spec verify` runs the
  documentation check. `node tools/docs-check/docs-check.mjs` reports 0 errors, and
  `./gradlew check`, `npm test` (kb-explorer) and the docs-check tests pass.

## Impact

| Area | Impact |
|---|---|
| Modules | `docs-check` (new, `tools/docs-check`), plus kb-server and kb-explorer by `impacts`. The ticket stays on kb-server, so its verify runs both. |
| Contracts (OpenAPI / Avro) | None. |
| Data (tables, migrations) | None. |
| Events / Kafka topics | None. |
| Consumers (oms-ui, downstream) | Every later kb-server or kb-explorer ticket: its `spec verify` also runs docs-check (adds about 2 s) and fails on documentation errors. |
| Knowledge base | `specs/project.md`, root `README.md` (Development), `tools/docs-check/README.md`. |

## Open Questions

- [resolved] Who edits `specs/config.json`? → A human. The agent writes the exact JSON in design.md
  and blocks at the implement stage until it is applied. Once it is, the AC-1 test passes.
- [resolved] Run the check by `impacts`, or ask every ticket to list `docs-check` in its modules? →
  assumption: `impacts`. Documentation can break with any code change (tool list, ports), and a
  module list is easy to forget.
- [deferred] The evidence fingerprint of `docs-check` covers only `tools/docs-check`. An edit to
  the root README after `spec verify` does not make the evidence stale; edits to the kb-server and
  kb-explorer READMEs do, through their modules. Safe to defer: the verify gate still needs a
  passing run after the last code change, and CI runs docs-check on every push. Closing the gap
  needs a spec-engine change (out of scope).
