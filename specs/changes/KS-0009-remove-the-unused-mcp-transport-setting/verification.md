# Verification — KS-0009: Remove the unused MCP transport setting

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Default profile answers `initialize` and `tools/list` over stdio; exactly the five tools; stdout only JSON-RPC | `io.kbserver.StdioTransportTest#defaultProfileServesMcpOverStdio` passed in the latest `spec verify` (evidence/kb-server-1.log, JUnit XML). It starts a child JVM with no profile, in a temporary directory with a clean environment. It parses every stdout line as JSON-RPC, then closes stdin, and checks that the server exits and that all its output until then was JSON-RPC. Before the fix it failed with "no answer with id 1 within 60 s" (T-1). Through the real entry points, `run-server-stdio.log` and the raw `run-server-sh.stdout` / `run-server-ps1.stdout` show both scripts writing exactly 2 stdout lines: the `initialize` answer and the `tools/list` answer with the five tools | PASS |
| AC-2 | default: web none, stdio on; `local`/`dev`: reactive :8091, stdio off | `io.kbserver.TransportProfilesTest#profilesChooseTheTransport` passed. It resolves the real `application*.yml` with Spring Boot's `ConfigDataEnvironmentPostProcessor` and also asserts that `mcp.transport` no longer resolves. Before the fix: "default: stdio transport expected true but was null" | PASS |
| AC-3 | No `mcp.transport` / `MCP_TRANSPORT` in config, scripts, READMEs, `.env.example` | `io.kbserver.TransportProfilesTest#removedTransportSwitchStaysGone` passed. Before the fix it listed both names in both run scripts. The nested YAML form in `application.yml` is covered by AC-2's resolved-property check | PASS |
| AC-4 | Docs say the profile chooses the transport | `kb-server/README.md` Run ("starts it with the default profile, which speaks MCP over stdin and stdout"; HTTP "with the `local` profile") and the Profiles table, which has a Transport column and the sentence "The profile is the only switch for the transport". The run scripts' headers say the same. `node tools/docs-check/docs-check.mjs`: 0 errors | PASS |
| AC-5 | `./gradlew check` passes; nothing removed or weakened | `spec verify` after `./gradlew cleanTest`: exit 0, 232 tests (229 before + 3 new), 0 failures. The HTTP tests pass unchanged: `KbServerApplicationTests` 3/3, `KnowledgeApiControllerTest` 12/12. No existing test file was edited | PASS |

## Goal Assessment

Met, and more than the ticket asked. The Goal was to remove the transport switch that no code
reads, or wire it up, and to keep the docs in step.
- The switch is gone from configuration and scripts (AC-3), and the docs say that the profile
  chooses the transport (AC-4).
- Checking the Goal's premise, "the transport follows the Spring profile", showed it was only half
  true: the default profile served no MCP at all. The approved proposal included that fix. Stdio
  clients that start `run-server.sh` now get answers (AC-1, `run-server-stdio.log`), and `local`/`dev`
  are unchanged (AC-2, AC-5).

Left out on purpose: running stdio and HTTP in one process, and any HTTP-side change.

## Policy Review

<!-- For each policy: PASS, N/A (with reason) or EXCEPTION (only if the design declared it).
     Answer the policy's review questions against the actual diff
     (`git diff $(git merge-base main HEAD)`), not against the design. -->

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No repository named: the child JVM serves the default sample repository from `application.yml`. |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path-taking entry point changed. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | No tool, resource or REST shape changed. Stdio now serves the same tools (AC-1), and the HTTP tests pass unchanged. |
| P-04 | Retrieval changes are measured | N/A | No retrieval change. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | `StdioTransportTest` and `TransportProfilesTest` were written first and failed for the right reasons (T-1), and passed after T-2/T-3. |
| P-06 | Simplicity and dependencies | PASS | No new dependency. A dead setting was removed, and one property per profile added. |
| P-07 | Observability and errors | PASS | stdout carries only JSON-RPC in the default profile (asserted); logs go to `logs/` and OTLP as before. |
| P-08 | Documentation follows behaviour | PASS | kb-server README (Run, Profiles) and the run scripts' comments updated; docs-check 0 errors. |

## Independent Review

The spec-reviewer agent found no blocking or major problem, and its verdict was goal met. It also
checked side effects of `stdio: true`:
- every in-process test activates `test`, which now switches stdio off;
- Docker Compose runs `dev`;
- a probe of the built jar with `</dev/null` showed that the server exits cleanly (exit 0) on end
  of input.

Its findings, all minor:
1. **The child JVM inherited the developer's environment.** An exported
   `SPRING_PROFILES_ACTIVE=local` would switch stdio off and fail the test, and the design's risk
   note claimed otherwise. Fixed: the `SPRING_*`, `KNOWLEDGE_*`, `OTLP_*` and `MCP_*` variables are
   removed, the profile is passed explicitly empty, and the design's risk note is corrected.
2. **The child ran in `kb-server/`**, writing to the developer's `logs/` and `.kb-index`, and
   reading `.env`. Fixed: it runs in a temporary directory, which is deleted afterwards, with the
   sample repository passed by path. The test class's Javadoc notes that test-source Spring
   components would load into the child (there are none).
3. **stdout after the last answer was not checked.** Fixed: the test closes stdin, asserts that the
   server exits within 30 s, and validates every line it wrote.
4. **`run-server-stdio.log` showed a re-serialised summary, not raw stdout, and `run-server.ps1`
   was not run.** Fixed: the raw stdout of both scripts is saved, and each has exactly 2 lines, both
   JSON-RPC.
5. **The scripts' Gradle build wrote to the same stdout the MCP client reads**, which mattered on a
   first run (wrapper download). Fixed: the build output goes to stderr in `run-server.sh` (`>&2`)
   and in `run-server.ps1` (`[Console]::Error`). Both scripts parse, and the transcripts in 4 were
   taken after this change.

After the fixes: `spec verify` (15:55:49Z) PASS with 232 tests, and docs-check 0 errors.

## Automated Evidence

`evidence/last-run.json`, ranAt 2026-12-11T15:55:49Z, from `spec verify` after
`./gradlew cleanTest`:
- Policy check: PASS.
- kb-server `gradlew check`: exit 0. JUnit XML: 232 tests, 0 failures, 0 errors.

Also run:
- `run-server-stdio.log` with the raw `run-server-sh.stdout` and `run-server-ps1.stdout`: both
  scripts with no profile, answering `initialize` and `tools/list` over stdio, with nothing else on
  stdout.
- `node tools/docs-check/docs-check.mjs`: 0 errors.

## Follow-ups

- None required. Optional: an MCP-client smoke test of `run-server.sh` in CI (KS-0008's workflow),
  if the transcripts here are not enough.

## Verdict

Verdict: GOAL MET
