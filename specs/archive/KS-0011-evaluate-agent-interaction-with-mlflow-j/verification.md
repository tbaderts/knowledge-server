# Verification — KS-0011: Evaluate agent interaction with MLflow judges

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

The Python tests are not part of `spec verify` yet (no `agent-evals` module in `specs/config.json`,
which agents may not edit; see Follow-ups). Their run is recorded in `pytest-run.log` in this
folder: `cd tools/agent-evals && uv run pytest -v`, **36 passed, exit code 0**, with the kb-server
jar fixture (no `KB_URL`) and docker present. The independent reviewer ran the suite separately and
got the same result.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | dataset valid against the sample; a bad case is named | `test_dataset.py::test_sample_dataset_is_valid_against_the_sample_repository`, `::test_unknown_expected_document_names_case_and_document`, `::test_case_without_expected_documents_is_rejected`, `::test_duplicate_ids_and_missing_question_are_rejected` (pytest-run.log) | PASS |
| AC-2 | tool_protocol: search then read of a cited document passes; no read fails with rationale | `test_scorers.py::test_tool_protocol_passes_search_then_read_of_cited_document`, `::test_tool_protocol_fails_without_read`, `::test_tool_protocol_fails_without_search`, `::test_tool_protocol_fails_when_read_document_was_not_in_search_results`, `::test_tool_protocol_fails_when_read_comes_before_the_search`, `::test_failed_reads_do_not_count` (pytest-run.log) | PASS |
| AC-3 | citation_validity against a running kb-server; unresolved citations listed | `test_scorers.py::test_citation_validity_passes_for_resolvable_citations`, `::test_citation_validity_lists_unresolved_citations`, `::test_citation_validity_fails_without_citations`, `::test_relative_markdown_links_are_not_citations` (real kb-server jar on the sample) | PASS |
| AC-4 | expected_documents_read iff an expected document was read; kb_tool_calls count and budget | `test_scorers.py::test_expected_documents_read`, `::test_kb_tool_calls_counts_and_budget`, `::test_failed_reads_do_not_count` | PASS |
| AC-5 | one run, one trace per case, every deterministic and judge assessment | `test_harness.py::test_evaluation_run_records_traces_and_all_assessments` (9 traces, 8 assessments each without errors, 8 `/mean` metrics); supported by `test_tracing.py`, `test_judges.py`, `test_agent.py`. Also observed against the Compose MLflow server: run `4e894a68…` in experiment `ks-0011-compose-smoke`, all 8 metrics, exit 0 | PASS |
| AC-6 | unreachable kb-server / missing credentials exit 2 naming URL or variable, nothing runs | `test_cli.py::test_unreachable_kb_server_exits_2_naming_url`, `::test_missing_api_key_exits_2_naming_variable`, `::test_missing_judge_key_exits_2_naming_variable`, `::test_invalid_dataset_exits_2_naming_the_case`, `::test_limit_below_one_is_rejected` (no MLflow store created) | PASS |
| AC-7 | mlflow service only under the `evals` profile | `test_compose.py::test_mlflow_service_only_in_evals_profile` (ran, not skipped). The service was also started (`docker compose --profile evals up -d mlflow`), answered `/health` 200 and received the run above; it was removed afterwards | PASS |
| AC-8 | docs check passes | `node tools/docs-check/docs-check.mjs` → `0 error(s)`, exit 0; `npm --prefix tools/docs-check test` → 24 pass, 0 fail | PASS |

## Goal Assessment

The goal asks for MLflow with evals and judges to test and evaluate the agent to knowledge-server
interaction. Delivered: an opt-in harness (`tools/agent-evals`) that lets Claude answer a dataset's
questions through kb-server's MCP endpoint only, records each run as an MLflow trace with one span
per tool call, and scores it with five code checks and three LLM judges, plus an MLflow server in
Docker Compose to browse the results. All of it is proven offline.

Gaps, stated plainly:

- **No live run, no baseline.** No `ANTHROPIC_API_KEY` was available in this session, so the
  Claude agent and the Anthropic judge have not run for real, and the baseline the proposal
  mentions ("records a baseline") does not exist yet. `ClaudeAgent` is covered by an offline test
  on scripted Agent SDK messages (options, tool-call pairing, errors), and the reviewer confirmed
  MLflow routes `anthropic:/…` judge models natively. What only a live run shows: that
  `allowed_tools=["mcp__knowledge"]` lets the agent call kb-server's tools without prompts, and
  real cost per case. **Before relying on the numbers, run `uv run agent-evals --limit 3` once.**
- The proposal's scope kept this live run conditional on a key, so the gap does not fail an AC; it
  is the first follow-up.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | dataset and tests use `examples/sample-knowledge`; other repositories by `--dataset`/`--kb-url`. `RepositoryNeutralityTest` 2/2 after `cleanTest` with `.venv` and `uv.lock` present; only cache folders were added to `SKIPPED_DIRS` |
| P-02 | Knowledge repositories are read-only and confined | PASS | no kb-server main code changed; the harness only calls read tools and `/api/kb/health`; the agent has `tools=[]` (no file access) |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | no contract change. The required-parameter quirk found is a follow-up, not changed here |
| P-04 | Retrieval changes are measured | N/A | no indexing, chunking or ranking change; `RetrievalEvalTest` untouched and green |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | every AC maps to tests above; tests were written before or with each module, and the review fixes went red first (`test_sdk_failure_keeps_the_calls_made_so_far`, `test_failed_reads_do_not_count`, `test_limit_below_one_is_rejected`) |
| P-06 | Simplicity and dependencies | PASS | Python, mlflow, claude-agent-sdk, pyyaml, pytest and the Compose service are decided in design.md (Alternatives & Decisions); no Gradle or npm dependency |
| P-07 | Observability and errors | PASS | no kb-server code; the CLI reports preflight errors as one stderr line with exit 2, run failures with exit 1; per-case agent errors are kept on the trace |
| P-08 | Documentation follows behaviour | PASS | new `tools/agent-evals/README.md`; root README Components, Quick start, Configuration (`MLFLOW_PORT`), Development; `.env.example` |

## Independent Review

spec-reviewer verdict: **MET**, every AC proven by tests it ran itself (29 passed at the time),
with one major and seven minor findings. Resolution (implement reopened, T-15 to T-18):

1. *major — `ClaudeAgent` untested.* Fixed: `tests/test_agent.py` scripts `claude_agent_sdk.query`
   and asserts tool-call pairing and order, bare names, `is_error`, answer and cost, the SDK
   options (MCP URL, `tools=[]`, `setting_sources=[]`, `allowed_tools`, model, budget), an error
   result and a call without a result.
2. *SDK exception lost partial calls.* Fixed: the query loop keeps the calls made so far and sets
   `error`; `test_sdk_failure_keeps_the_calls_made_so_far`.
3. *kb-server evidence up-to-date, not rerun.* Fixed: `./gradlew cleanTest check` (226 tests, 0
   failures, neutrality 2/2), then `spec verify` again.
4. *pytest log truncated.* Fixed: re-recorded complete (36 passed, exit code 0). It stays beside
   the ticket documents because `evidence/` is written only by `spec verify`.
5. *failed reads counted.* Fixed: `tool_protocol` and `expected_documents_read` ignore reads that
   returned an error; `test_failed_reads_do_not_count`.
6. *README Configuration missed `MLFLOW_PORT`.* Fixed.
7. *`--limit 0` ran everything.* Fixed: `--limit` must be ≥ 1; `test_limit_below_one_is_rejected`.
8. *verification.md unfilled; must say no live run.* This document; see Goal Assessment.

The reviewer re-checked findings 1–7 and confirmed each fixed (it reran the new tests: 7 passed);
finding 8 is this document, completed after that re-check.

## Automated Evidence

`evidence/last-run.json`: ran 2026-12-11T12:52:37Z, result **pass**, modules `kb-server`, policy
check PASS (changes since main, merge-base cf829168, no errors or warnings), `./gradlew check`
exit 0 (`evidence/kb-server-1.log`). That log shows `:test UP-TO-DATE` because the tests ran
fresh seconds earlier with `./gradlew cleanTest check` (exit 0, 226 tests, 0 failures): the proof
that `RepositoryNeutralityTest` ran against the tree with `tools/agent-evals` is
`kb-server/build/test-results/test/TEST-io.kbserver.RepositoryNeutralityTest.xml` (2 tests, 0
failures, 2026-12-11T12:52:11Z). Python suite: `pytest-run.log`, 36 passed, exit 0.

## Follow-ups

- **Live pilot and baseline**: `ANTHROPIC_API_KEY=… uv run agent-evals --limit 3`, then the full
  dataset; record the first numbers (and decide on floors later, as the proposal defers).
- **Add the module to `specs/config.json`** (human only): `"agent-evals": {"cwd": "tools/agent-evals",
  "verify": ["uv run pytest"]}`, so `spec verify` runs the Python suite. The tests need the kb-server
  jar (`./gradlew bootJar`); the root README's Components table already links the tool, as the
  docs check's `COMPONENT-LINKS` rule will then require.
- **kb-server tool schemas mark optional parameters required** (found by this harness):
  `readKnowledgeBase` requires `anchor`, `offset`, `limit`; `searchKnowledgeBase` requires `topK`,
  `category`, `status`, `type`, `tag`, because those parameters lack `@ToolParam(required = false)`.
  Agents must send placeholder values or get a validation error. Making them optional is additive
  (P-03) and a good first change to measure with this harness, before and after.
- Optional: export kb-server's OTLP spans to the MLflow server and join them to agent traces
  (out of scope here).

## Verdict

Verdict: GOAL MET
