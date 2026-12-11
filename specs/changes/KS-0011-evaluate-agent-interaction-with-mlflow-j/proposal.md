# Proposal — KS-0011: Evaluate agent interaction with MLflow judges

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

kb-server exists to serve coding agents, but today only the retrieval engine is measured:
`RetrievalEvalTest` scores BM25 hits for golden queries (recall@5, MRR). Nothing measures what the
agent actually does with the MCP tools: whether it orients with `getKnowledgeBaseOverview`, phrases
useful searches, reads the cited section before relying on it (the protocol the README prescribes),
cites real `repository/path#anchor` locations, and ends up with a correct, grounded answer. Tool
descriptions, result formatting (markdown hits, in-band guidance) and prompts are the server's main
lever on agent behaviour (kb-server README, "Purpose"), and changes to them ship unmeasured. A
retrieval change can also pass the recall floor yet make agents worse, or the reverse.

The ticket goal asks for MLflow with evals and judges to test and evaluate the agent to
knowledge-server interaction. Doing nothing means tool-surface changes keep being judged by
anecdote, and regressions in agent behaviour surface only in real use.

## What Changes

- A new, opt-in **agent eval harness** in `tools/agent-evals/` (Python, run with `uv`): it runs an
  agent against kb-server over MCP for each case of a golden **agent eval dataset**, records each
  run as an MLflow trace, and scores it with MLflow scorers.
- An **agent eval dataset** for the sample repository: questions with the documents an agent should
  read and the facts a correct answer contains.
- **Deterministic scorers** (no model call), computed from the trace and answer:
  - `tool_protocol`: the agent searched and read a cited section before answering;
  - `citation_validity`: every `repository/path#anchor` citation in the answer resolves on kb-server;
  - `expected_documents_read`: the agent read at least one expected document;
  - `kb_tool_calls`: the number of knowledge-base tool calls, failing above a per-case budget.
- **LLM judges** (MLflow judge scorers, configurable judge model): answer correctness against the
  expected facts, groundedness of the answer in the sections the agent read, and relevance to the
  question.
- An optional **MLflow tracking server** service in `docker-compose.yml`, behind a Compose profile so
  `docker compose up` is unchanged.
- **Documentation**: a README in `tools/agent-evals/` and a pointer in the root README's
  Development section, next to the retrieval eval.
- No change to kb-server's code, MCP tools, resources or REST API. Nothing is **BREAKING**.

## Scope

### In scope

- The harness, dataset, scorers and judges above, with offline tests (fake agent, fake judge, local
  MLflow file/sqlite store) that need neither an API key nor a running model.
- One agent implementation: Claude (Claude Agent SDK) connected to kb-server's streamable HTTP
  endpoint `/mcp`.
- Running against the sample repository by default, and against another repository with its own
  dataset by argument (mirroring `-Pkb.eval.golden` for the retrieval eval).
- The MLflow service in Docker Compose (profile `evals`).

### Out of scope

- Running agent evals in CI or in `./gradlew check`: they cost model calls and are
  non-deterministic. Only the offline tests are meant for automated runs.
- Exporting kb-server's own OTLP spans into MLflow and joining them to agent traces (follow-up).
- Other agents (GitHub Copilot, Cursor, other model providers) beyond keeping the agent behind an
  interface a later ticket can implement.
- Changing tool descriptions, prompts or retrieval based on eval results (later tickets use the
  harness to measure such changes).
- Pass/fail floors for judge scores; this ticket establishes the measurement and records a baseline.

## Acceptance Criteria

- **AC-1** — Given the sample agent eval dataset, when the dataset validation test runs against
  `examples/sample-knowledge`, then every case has a question and at least one expected document,
  and every expected document exists in the repository; and given a dataset with a case whose
  expected document does not exist, when it is loaded, then loading fails with an error naming the
  case and the missing document.
- **AC-2** — Given a recorded agent trace that calls `searchKnowledgeBase` and then
  `readKnowledgeBase` on a path returned by that search before the final answer, when
  `tool_protocol` scores it, then the result is pass; and given a trace that answers without any
  `readKnowledgeBase` call, then the result is fail with a rationale naming the missing step.
- **AC-3** — Given an answer whose citations all resolve on a running kb-server (sample repository),
  when `citation_validity` scores it, then the result is pass; and given an answer citing a
  non-existent path or anchor, then the result is fail and the rationale lists each unresolved
  citation.
- **AC-4** — Given a trace and a case's expected documents, when `expected_documents_read` scores
  it, then it passes if and only if at least one `readKnowledgeBase` call targets an expected
  document; and `kb_tool_calls` records the number of knowledge-base tool calls as its value and
  fails when that number exceeds the case's budget.
- **AC-5** — Given a fake agent and a fake judge model with a local MLflow store, when the harness
  runs the sample dataset, then one MLflow evaluation run is recorded with one trace per case and
  an assessment for every deterministic scorer and every LLM judge (correctness, groundedness,
  relevance) on every trace.
- **AC-6** — Given kb-server is not reachable at the configured URL, when the harness starts, then
  it exits with a non-zero code and a message naming the URL, before any case runs; and given no
  credentials for the agent or judge model, when the harness starts in live mode, then it exits
  non-zero with a message naming the missing setting.
- **AC-7** — Given `docker-compose.yml`, when `docker compose config --services` runs without a
  profile, then the MLflow service is not listed, and with `--profile evals` it is listed.
- **AC-8** — Given the new and changed READMEs, when the documentation check
  (`node tools/docs-check/docs-check.mjs`) runs, then it passes.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server (only its role as the system under test, plus docs); new tool `tools/agent-evals` outside the configured modules |
| Contracts (OpenAPI / Avro) | none: MCP tools, `kb://` resources and REST responses unchanged (P-03) |
| Data (tables, migrations) | none; MLflow keeps its own store (local directory or the Compose volume) |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none; consumer repositories may later run the harness with their own dataset |
| Knowledge base | root README (Development, Quick start note on the `evals` profile), new `tools/agent-evals/README.md` |

## Open Questions

- [resolved] Which agent drives the evals? → assumption: Claude via the Claude Agent SDK over
  kb-server's streamable HTTP `/mcp`, since it is closest to Claude Code, the primary client. The
  agent sits behind a small interface so others can be added.
- [resolved] Which judge model? → assumption: a Claude model through MLflow's judge model setting,
  configurable by argument and environment, so it can be swapped without code changes.
- [resolved] Python is a new language in this repository. → assumption: acceptable for a tool
  outside the shipped components, like `tools/docs-check` is Node; the design records the
  dependency decision (P-06).
- [resolved] `spec verify` only runs the modules in `specs/config.json`, and agents may not edit
  that file. → assumption: as for KS-0010, a human adds an `agent-evals` module
  (`cwd: tools/agent-evals`, `verify: ["uv run pytest"]`) before the verify stage; until then the
  offline tests are run and recorded by hand in verification.md.
- [deferred] Floors for judge scores → safe to defer: without a baseline any floor is a guess; this
  ticket records the first baseline.
