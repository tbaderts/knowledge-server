# Tasks — KS-0010: Run the docs check in spec verify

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

- [x] **T-1** Write the COMPONENT-LINKS cwd fixture tests and the specs/config.json wiring tests; see them fail (AC-1, AC-4)
  - files: tools/docs-check/test/docs-check.test.mjs, tools/docs-check/test/repo.test.mjs
  - verify: `cd tools/docs-check && node --test test/docs-check.test.mjs test/repo.test.mjs` fails only on "component linked by its cwd folder passes", "component linked by neither name nor cwd is reported" and "spec verify runs docs-check"
- [x] **T-2** COMPONENT-LINKS accepts a link to the module's cwd folder (AC-4)
  - files: tools/docs-check/docs-check.mjs
  - verify: `cd tools/docs-check && node --test test/docs-check.test.mjs` passes
- [x] **T-3** Block for the human edit of specs/config.json (docs-check module, impacts on kb-server and kb-explorer) as given in design.md (AC-1)
  - files: specs/config.json (human)
  - verify: `cd tools/docs-check && node --test test/repo.test.mjs` passes and `node specs/tools/spec.mjs status KS-0010` shows verification with kb-server and docs-check
- [x] **T-4** Update specs/project.md, the root README and the docs-check README (AC-5)
  - files: specs/project.md, README.md, tools/docs-check/README.md
  - verify: `node tools/docs-check/docs-check.mjs` reports 0 errors
- [x] **T-5** Injected-failure run: a broken README link makes spec verify fail; save the output, remove the link (AC-3)
  - files: specs/changes/KS-0010-run-the-docs-check-in-spec-verify/docs-failure-run.log
  - verify: the saved output shows docs-check exit 1, `verify: FAIL`, exit 1, and `git diff kb-server/README.md` shows no change left behind by this task
- [x] **T-6** Full runs: spec verify green with the docs-check commands in the evidence; kb-explorer npm test (AC-2, AC-5)
  - files: (none)
  - verify: `node specs/tools/spec.mjs verify KS-0010` exits 0 and `evidence/last-run.json` lists both docs-check commands with exit 0; `cd kb-explorer && npm test` passes

## Notes

- T-3 needs a human: agents may not edit `specs/config.json`. The agent blocks the ticket after T-2.
- T-1 verify corrected while running it: "neither name nor cwd" also fails before T-2, because today's finding does not name the `cwd` folder (`tools/tooling/`).
- T-4 done before T-3, so the human is needed only once: the documents do not depend on the configuration.
