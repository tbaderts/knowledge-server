# Verification — KS-0014: Mark optional tool parameters as optional

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

All tests are in `kb-server/src/test/java/io/kbserver/McpToolContractTest.java`. They use a real MCP
client against the running server, and ran in `evidence/kb-server-1.log` (report:
`kb-server/build/test-results/test/TEST-io.kbserver.McpToolContractTest.xml`, 8 tests, 0 failures,
0 skipped).

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Only `query` and `path` are required | `McpToolContractTest#onlyTheQueryAndThePathAreRequired` | PASS |
| AC-2 | Required parameters of the other three tools | `McpToolContractTest#requiredParametersOfTheOtherTools` | PASS |
| AC-3 | Search with only `query` equals `topK` 5 without filters | `McpToolContractTest#searchWithOnlyAQueryUsesTheDefaults` | PASS |
| AC-4 | Read with only `path`; with `path` and `anchor` | `McpToolContractTest#readWithOnlyAPathReturnsTheDocument`, `#readWithPathAndAnchorReturnsTheSection` | PASS |
| AC-5 | Placeholders give the same answer | `McpToolContractTest#placeholdersGiveTheSameAnswerAsLeavingThemOut` | PASS |
| AC-6 | Names and types kept, eight descriptions | `McpToolContractTest#parametersKeepTheirNamesAndTypesAndAreDescribed` | PASS |
| AC-7 | A missing required parameter is a readable error; the server goes on | `McpToolContractTest#missingRequiredParameterIsAReadableErrorAndTheServerGoesOn` | PASS |

Before the fix, the tests for AC-1, AC-3, AC-4 (both), AC-5 and AC-6 failed on their assertions. The
AC-2 and AC-7 tests passed, as the design predicted. The reviewer repeated this against `main`'s
`KnowledgeBaseTools.java`, with the same result.

## Goal Assessment

The Goal asks that agents no longer have to send placeholder values, or get a validation error, for
the eight parameters it names. All eight are optional in the schema that `tools/list` returns, and
calls without them pass the MCP SDK's validation and answer with the existing defaults. The defect
was real for every caller: before the change the server refused a search with only `query`.

Left out on purpose (proposal, Out of scope): measuring the effect on agents with the evaluation
harness, which needs an API key.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Descriptions name no repository; the test uses the sample repository. |
| P-02 | Knowledge repositories are read-only and confined | N/A | No new entry point that takes a path; path resolution is unchanged. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | Required → optional only. AC-5 and AC-6 cover old calls, names and types. |
| P-04 | Retrieval changes are measured | N/A | No change to indexing, ranking or search defaults. `RetrievalEvalTest` passed in `./gradlew check`. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Tests written and seen failing first; every AC has one. |
| P-06 | Simplicity and dependencies | PASS | Eight annotations; no new dependency. |
| P-07 | Observability and errors | PASS | A missing parameter stays a readable tool error (AC-7); logging unchanged. |
| P-08 | Documentation follows behaviour | PASS | kb-server README updated; the note for consumers is under Follow-ups. |

## Independent Review

The spec-reviewer agent's verdict was MET, with no blocking or major findings. Its two minor ones:

1. The whole-document test did not check text from the end of the document. **Fixed:** it now also
   expects the last sentence of `late-fees.md`. This was the only change after the review.
2. The docstring change in `tools/agent-evals/agent_evals/agent.py` is not named in the proposal or
   the design. **Kept:** the old text said the schema requires every parameter, which this ticket
   makes untrue. It is recorded in tasks.md (T-3 and Notes); no harness behaviour changed.

## Automated Evidence

`evidence/last-run.json`, 2026-12-24 12:34 UTC, result **pass**, run with Node 22.24.0:

| Module | Command | Exit |
|---|---|---|
| kb-server | `./gradlew check` | 0 (288 tests, 0 failures, 1 skipped) |
| docs-check | `node docs-check.mjs --root ../..` | 0 |
| docs-check | `npm test` | 0 |

Policy check: PASS, no warnings. The skipped test, in `ConceptRelationsTest`, applies only to file
systems that ignore case.

Two earlier runs failed, neither because of this change:
- the first ran docs-check's `npm test` with Node 18, which is too old for it;
- the third failed on `ChatProviderAnthropicKeyTest#keyNeverLeaks`, with a 5 s request timeout while
  the machine was overloaded (load 18 on 4 cores). The test was not changed. It passed in the
  first run and in the final one, which ran under similar load.

## Follow-ups

- **Consumers (P-08):** rebuild kb-server and reconnect MCP clients, so that they list the tools
  again. Clients that keep the old schema go on working.
- **Agent evaluation:** compare runs before and after this change with `tools/agent-evals` (needs an
  API key).
- **`ChatProviderAnthropicKeyTest` is sensitive to load:** it uses WebTestClient's default 5 s
  timeout. A longer timeout would make `./gradlew check` steadier on a busy machine.
- **`spec verify` needs Node 22 or later** for docs-check's `npm test`. With Node 18 it fails with
  "Could not find … test/*.test.mjs", which does not point at the cause.
- **Commit:** the changes to `specs/README.md`, `specs/tools/spec.mjs` and
  `specs/tools/.spec-tooling` in the working tree come from an engine update, not from this ticket.

## Verdict

Verdict: GOAL MET
