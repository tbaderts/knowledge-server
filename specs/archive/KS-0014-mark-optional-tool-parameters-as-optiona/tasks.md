# Tasks — KS-0014: Mark optional tool parameters as optional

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

- [x] **T-1** Write the contract test over a real MCP client: one test per row of the design's Test Strategy (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7)
  - files: kb-server/src/test/java/io/kbserver/McpToolContractTest.java
  - verify: `./gradlew test --tests '*McpToolContractTest'` in kb-server fails on assertions for AC-1, AC-3, AC-4, AC-5 and AC-6, and passes for AC-2 and AC-7
- [x] **T-2** Annotate the eight optional parameters with `@ToolParam(required = false)` and the descriptions from the design (AC-1, AC-3, AC-4, AC-5, AC-6)
  - files: kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java
  - verify: `./gradlew test --tests '*McpToolContractTest'` in kb-server passes
- [x] **T-3** Say in the README that `?` parameters can be left out, extend the reconnect note, and correct the comment in the evaluation harness (AC-1)
  - files: kb-server/README.md, tools/agent-evals/agent_evals/kb.py, tools/agent-evals/agent_evals/agent.py
  - verify: `node tools/docs-check/docs-check.mjs` reports 0 errors, and `git diff tools/agent-evals` shows comment and docstring lines only
- [x] **T-4** Run spec verify
  - files: none
  - verify: `node specs/tools/spec.mjs verify KS-0014` exits 0

## Notes

- T-3 also corrects the docstring of `search_arguments` in `agent.py`, which said the same as the
  comment in `kb.py`. It was found while checking the harness for other mentions.
