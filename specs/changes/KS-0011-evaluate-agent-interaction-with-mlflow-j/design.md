# Design — KS-0011: Evaluate agent interaction with MLflow judges

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- **What is measured today.** `kb-server/src/test/java/io/kbserver/index/RetrievalEvalTest.java`
  runs the golden queries in `kb-server/src/test/resources/retrieval-evals/golden-queries.yaml`
  against the sample repository (BM25 only) and asserts recall@5 and MRR floors. It measures the
  index, not an agent.
- **What an agent sees.** The MCP tools in `io.kbserver.kb.KnowledgeBaseTools`
  (`getKnowledgeBaseOverview`, `searchKnowledgeBase`, `readKnowledgeBase`) and
  `RelatedKnowledgeTool` (`getRelatedKnowledge`) return markdown. Search hits carry the citation in
  backticks (`### 1. [sample] \`sample/concepts/loan-lifecycle.md#states\``). `readKnowledgeBase`
  with an unknown path or anchor returns text starting with `Error:` (it does not throw), with an
  unknown anchor listing the available ones. The streamable HTTP endpoint is `/mcp` under the `dev`
  profile (`application-dev.yml` enables the web server); `GET /api/kb/health` answers
  `{"status": …, "documentCount": n}`.
- **Closest existing examples.** For the tool's shape: `tools/docs-check` (a self-contained tool
  outside the shipped components, its own README and tests, run from the repository root). For the
  eval's shape: `RetrievalEvalTest` (golden set next to the sample, override for another
  repository, the format described in the golden file's header).
- **Installed APIs checked** (in a scratch environment, MLflow 3.18.1, claude-agent-sdk 0.2.192):
  - `mlflow.genai.evaluate(data, scorers, predict_fn)` calls `predict_fn(**record["inputs"])` and
    passes `expectations` to scorers.
  - `mlflow.genai.judges.make_judge(name, instructions, model, feedback_value_type, base_url)` uses
    `{{ inputs }}`, `{{ outputs }}`, `{{ expectations }}`; with `model="openai:/…"` and `base_url`
    it posts an OpenAI chat-completions request, which a local fake server can answer (verified).
  - `@mlflow.genai.scorers.scorer` functions receive `inputs`, `outputs`, `expectations`, `trace`
    and return `Feedback(value, rationale)`.
  - `mlflow.anthropic.autolog()` patches `ClaudeSDKClient` and builds its spans after the
    conversation, as `tool_<mcp name>` TOOL spans under a separate `claude_code_conversation` root.
  - The Agent SDK bundles the Claude Code CLI. `ClaudeAgentOptions` has `mcp_servers`, `tools`,
    `allowed_tools`, `setting_sources`, `system_prompt`, `model`, `max_turns`, `max_budget_usd`,
    `cwd`. `query()` yields `AssistantMessage` (with `ToolUseBlock`s), `UserMessage` (with
    `ToolResultBlock`s) and a final `ResultMessage` (`result`, `total_cost_usd`, `is_error`).
- **Hazard found.** `RepositoryNeutralityTest` walks the whole repository except `SKIPPED_DIRS`;
  a Python virtual environment in `tools/agent-evals/.venv` would be scanned (thousands of
  third-party files, some with words like "orders"). The docs check walks only its globs.
- **Docs read:** root README (Development, Retrieval eval), kb-server README (Purpose, Testing,
  Telemetry), `tools/docs-check/README.md` and its config, `specs/project.md`, the policies.

## Approach

A Python package `agent_evals` in `tools/agent-evals/`, managed by `uv` (`pyproject.toml`,
committed `uv.lock`), with an entry point `agent-evals`.

```mermaid
flowchart LR
  CLI[agent-evals CLI] -->|preflight: health, credentials, dataset| KB[(kb-server)]
  CLI --> EV[mlflow.genai.evaluate]
  EV -->|predict_fn question| RC[run_case: AGENT span]
  RC --> AG[Agent: ClaudeAgent or FakeAgent]
  AG -->|MCP over HTTP /mcp| KB
  RC -->|one TOOL span per call| TR[(MLflow trace)]
  EV --> SC[deterministic scorers] --> TR
  SC -->|citation_validity: readKnowledgeBase| KB
  EV --> JD[LLM judges: make_judge] -->|judge model| LLM[(Claude / fake)]
  EV --> ST[(MLflow tracking: local dir or Compose service)]
```

Modules (all under `tools/agent-evals/agent_evals/`):

| File | Responsibility | What-Changes bullet |
|---|---|---|
| `dataset.py` | `EvalCase` (`id`, `question`, `expected_documents`, `expected_facts`, `max_tool_calls`, default 8), `load_dataset(path, document_exists)`, `to_eval_records(cases)` → `[{"inputs": {"question"}, "expectations": {"expected_facts", "expected_documents", "max_tool_calls"}}]`. `DatasetError` names the case id and the problem. | dataset |
| `kb.py` | `KbClient(base_url)`: `health()` (GET `/api/kb/health`, raises `KbUnavailable` naming the URL), `read(path, anchor)` through MCP `readKnowledgeBase` over streamable HTTP (the `mcp` package, already a dependency of the Agent SDK), `resolves(citation)` (`False` when the answer starts with `Error:`), `document_exists(path)`. | citation_validity, dataset |
| `agent.py` | `ToolCall(name, arguments, output, is_error)` with `name` the bare tool name (the `mcp__knowledge__` prefix stripped); `AgentRun(answer, tool_calls, cost_usd)`; `Agent` protocol `run(question) -> AgentRun`; `ClaudeAgent` (Agent SDK) and `ScriptedAgent` (replays a fixed list of calls against a real `KbClient` and returns a fixed answer, used by tests and `--agent fake`). | harness |
| `tracing.py` | `run_case(agent)` returns a `predict_fn(question)` decorated with `@mlflow.trace(span_type=AGENT, name="agent")` that runs the agent and opens one child TOOL span per `ToolCall`, in call order, named after the tool, with `arguments` as inputs and `{"result": output}` as outputs. | harness, traces |
| `scorers.py` | The four deterministic scorers (below) as `@scorer` functions; helpers `tool_calls(trace)` (TOOL spans in start order), `citations(text)`. | deterministic scorers |
| `judges.py` | `build_judges(model, base_url)` → `correctness`, `relevance` (`make_judge`) and `groundedness` (a `@scorer` that collects the `readKnowledgeBase` outputs from the trace and asks a `make_judge` judge whether the answer is supported by them). All return `"yes"`/`"no"`. | LLM judges |
| `cli.py` | Argument parsing, preflight, `mlflow.set_tracking_uri/set_experiment`, `mlflow.genai.evaluate`, summary line, exit codes. | harness |

**Deterministic scorers** (all return `Feedback` with `value` `True`/`False` or a number, and a
rationale):

- `tool_protocol`: pass iff there is a `searchKnowledgeBase` call and, after it, a
  `readKnowledgeBase` call whose `path` (before any `#`) is a document cited in the output of an
  earlier search. Rationales for failure: "no searchKnowledgeBase call", "no readKnowledgeBase
  call", "no readKnowledgeBase of a document returned by an earlier search".
- `citation_validity`: extracts `<repository>/<path>.md[#anchor]` citations from the answer
  (regex `[A-Za-z0-9_.-]+/[^\s`'"()<>]+?\.md(?:#[A-Za-z0-9_-]+)?`), resolves each with
  `KbClient.resolves`. Pass iff at least one citation and all resolve; the rationale lists the
  unresolved ones (or "no citations").
- `expected_documents_read`: pass iff a `readKnowledgeBase` call's path (without anchor) is in
  `expectations.expected_documents`.
- `kb_tool_calls`: value = number of knowledge-base tool calls; a second feedback
  `kb_tool_calls_within_budget` is `True` iff that number ≤ `expectations.max_tool_calls`
  (two names so the count aggregates as a number and the budget as a pass rate).

**LLM judges** (`feedback_value_type=Literal["yes","no"]`):

- `correctness`: "Does {{ outputs }} answer {{ inputs }} and state every fact in
  {{ expectations }} (expected_facts) without contradicting any?"
- `relevance`: "Does {{ outputs }} directly address the question in {{ inputs }}?"
- `groundedness`: the scorer passes `inputs={"question", "sections": [read outputs]}` and
  `outputs=answer` to a judge asking "Is every claim in the answer supported by the sections?";
  with no `readKnowledgeBase` call it returns `no` with rationale "no sections were read", without
  a model call.

**ClaudeAgent** options: `mcp_servers={"knowledge": {"type": "http", "url": "<kb-url>/mcp"}}`,
`tools=[]` (no built-in file, shell or web tools, so the knowledge base is the only source),
`allowed_tools=["mcp__knowledge"]`, `setting_sources=[]` (no user or project settings, CLAUDE.md
or hooks leak in), `cwd` a fresh temporary directory, `model` from `--agent-model` (default
`claude-sonnet-5-5`), `max_turns` 15, `max_budget_usd` from `--max-budget-usd` (default 0.50 per
case). System prompt, deliberately thin so the server's own tool descriptions drive behaviour:
"Answer the user's question using the knowledge base tools. Cite every source you rely on as
`repository/path#anchor`." It consumes `query()` messages, pairs `ToolUseBlock`/`ToolResultBlock`
by id into `ToolCall`s, and takes the answer from `ResultMessage.result`.

**CLI**:

```
uv run agent-evals [--dataset datasets/sample.yaml] [--kb-url http://localhost:8091]
                   [--agent claude|fake] [--agent-model claude-sonnet-5-5]
                   [--judge-model anthropic:/claude-sonnet-5-5] [--judge-base-url URL]
                   [--experiment kb-agent-evals] [--max-budget-usd 0.5] [--limit N]
```

`MLFLOW_TRACKING_URI` selects the store (default `./mlruns` in the working directory, or
`http://localhost:5000` for the Compose service). Preflight, in order, before any case runs:
(1) `KbClient.health()`; (2) credentials: `--agent claude` needs `ANTHROPIC_API_KEY`; a judge
model `anthropic:/…` needs `ANTHROPIC_API_KEY`, `openai:/…` needs `OPENAI_API_KEY` (other
providers are not checked); (3) `load_dataset` with `KbClient.document_exists`. A failure prints
`agent-evals: <message>` to stderr and exits **2**. Success exits **0** whatever the scores (a
measurement, not a gate) and prints the run id and the aggregate metrics. Unexpected errors exit 1.

**Dataset** `tools/agent-evals/datasets/sample.yaml`: about 8 cases derived from the golden queries
of `RetrievalEvalTest` (same documents), each with expected facts taken from the sample documents,
plus one multi-document question. The header documents the format, as the golden file does.

**Docker Compose**: a service `mlflow` (image `ghcr.io/mlflow/mlflow:v3.18.1`, command
`mlflow server --host 0.0.0.0 --port 5000 --backend-store-uri sqlite:////mlflow/mlflow.db
--artifacts-destination /mlflow/artifacts`, port `${MLFLOW_PORT:-5000}:5000`, volume
`mlflow-data:/mlflow`, `profiles: [evals]`).

**kb-server**: only `RepositoryNeutralityTest.SKIPPED_DIRS` gains `.venv`, `__pycache__`,
`.pytest_cache`, `mlruns`; `.gitignore` gains the same plus `mlflow.db`.

## Contract Changes

None: kb-server's MCP tools, `kb://` resources and REST API are unchanged; the harness only
consumes them. New, tool-local interfaces (not consumed by other repositories yet):

- dataset file:
  ```yaml
  cases:
    - id: loan-states                       # unique, [a-z0-9-]+
      question: "What states can a loan be in?"
      expected_documents: [sample/concepts/loan-lifecycle.md]
      expected_facts: ["…", "…"]
      max_tool_calls: 8                     # optional, default 8
  ```
- the CLI arguments and exit codes above; the MLflow metric names `tool_protocol`,
  `citation_validity`, `expected_documents_read`, `kb_tool_calls`, `kb_tool_calls_within_budget`,
  `correctness`, `relevance`, `groundedness`.

## Data & Persistence

None in kb-server or the knowledge repositories. MLflow writes runs, traces and assessments to its
own store: `./mlruns` (gitignored) by default, or the `mlflow-data` Compose volume.

## Events & Messaging

None — no events or messaging are involved.

## Domain, State & Orchestration

None — no state machine. Error handling of the harness:

| Condition | Behaviour |
|---|---|
| kb-server unreachable or health not 2xx | exit 2, `agent-evals: kb-server is not reachable at <url> (<cause>)`, no case runs |
| missing `ANTHROPIC_API_KEY` / `OPENAI_API_KEY` | exit 2, names the variable and what needs it |
| dataset invalid (missing field, duplicate id, unknown expected document) | exit 2, names the case id and the field or document |
| one case's agent run fails (SDK error, budget exceeded) | that row's trace carries the error; scorers score what exists; the run continues |
| judge call fails | MLflow records an assessment error on that row; the summary reports error counts |

## Alternatives & Decisions

- **Python and MLflow** — a Python tool in `tools/agent-evals`, with dependencies `mlflow`,
  `claude-agent-sdk`, `pyyaml`, and `pytest` as a dev dependency, managed by `uv`. Rejected: a Java
  harness inside kb-server's Gradle build (MLflow's evaluation, judges and trace UI exist only in
  Python; it would add model calls and their cost to `./gradlew check`); promptfoo or a homemade
  scorer framework (the goal names MLflow, and MLflow gives traces, a UI and judge alignment out of
  the box). It lives in `tools/` like `docs-check` because it is not shipped and is not part of
  either component. This is the P-06 decision for the new language and libraries.
- **Own trace spans instead of `mlflow.anthropic.autolog()`** — autolog builds its spans after the
  conversation under a separate root, so they would not sit inside the evaluation trace that
  scorers receive, and its span names embed the MCP server prefix. The harness builds one TOOL span
  per call itself from the agent's `ToolCall`s, so fake and real agents produce identical traces
  and the scorers are tested on exactly what live runs produce.
- **Groundedness as a scorer over read sections, not the built-in `RetrievalGroundedness`** — the
  built-in needs RETRIEVER spans; the agent's reads are tool calls. Passing only the read sections
  keeps the judge prompt small and the criterion explicit.
- **Judges via `make_judge`, not built-in `Correctness`/`RelevanceToQuery`** — `make_judge`
  accepts `base_url`, which lets the tests use a local fake model, and keeps the rubric in this
  repository. Rejected: patching MLflow internals in tests.
- **A thin system prompt** — the eval measures how well the server's tool descriptions and answers
  guide an agent; a prompt that prescribes "search, then read" would measure prompt-following.
- **Real kb-server in the tests** — a pytest session fixture starts the built kb-server jar
  (`kb-server/build/libs/kb-server-*-SNAPSHOT.jar`, `dev` profile, free port, sample repository,
  embeddings off, index cache in a temp dir) unless `KB_URL` is set. Rejected: a Python stub of
  the MCP server, which would test the scorers against a copy of the citation format rather than
  the real one. The fixture fails with "run ./gradlew bootJar in kb-server" when the jar is absent.
- **Exit 0 on low scores** — the harness measures; floors are deferred (proposal).
- **Compose profile** — the service is opt-in so `docker compose up` keeps its current footprint.
- **Changed during implementation: every tool argument is sent.** kb-server's MCP schemas list
  parameters without `@ToolParam(required = false)` as required (`readKnowledgeBase`: `path`,
  `anchor`, `offset`, `limit`; `searchKnowledgeBase`: `query`, `topK`, `category`, `status`,
  `type`, `tag`), and calls that omit them fail schema validation. The harness's own MCP calls
  (citation checks, scripted agents) send all of them. Changing the schema is a kb-server contract
  change and out of scope; it is recorded as a follow-up, since agents meet the same friction.
- **Changed during implementation: judges aggregate as `mean`.** `make_judge` gives `yes`/`no`
  judges no aggregation, so their scores were missing from the run's metrics; each judge's
  `aggregations` is set to `["mean"]` (a pass rate), and the harness test asserts all eight metrics.
- **Changed during implementation: citations start with a letter or digit.** Answers that quote a
  section carry its relative markdown links (`../concepts/x.md`), which the first pattern took for
  citations. The repository segment must now start with a letter or digit.
- **Changed during implementation: default store.** Without `MLFLOW_TRACKING_URI`, MLflow 3.18
  writes to `./mlflow.db` (not `./mlruns`); both are gitignored and `uv run mlflow ui` opens it.

## Risks & Mitigations

- **Cost of live runs.** `max_budget_usd` per case, `--limit`, and judges are three calls per case;
  the README states the rough cost. Tests never call a real model.
- **Non-determinism.** Judges and agent vary run to run; the deterministic scorers carry the
  checkable signal, and judge scores are reported as rates with the dataset size.
- **`allowed_tools=["mcp__knowledge"]` semantics** (server-level allow) are only exercised in a live
  run; the verification records one live pilot run if an API key is available, otherwise it is
  stated as not verified.
- **The neutrality test scanning `.venv`.** `SKIPPED_DIRS` gains the Python cache folders; the lock
  file is scanned and is checked to contain no forbidden words.
- **Jar staleness in tests.** The fixture uses whatever jar is built; the README says to run
  `./gradlew bootJar` first.
- **`spec verify` does not run the Python tests** until a human adds the module to
  `specs/config.json` (proposal assumption); verification.md records the pytest run either way.

## Test Strategy

All Python tests are under `tools/agent-evals/tests/`, run with `cd tools/agent-evals && uv run
pytest`. `conftest.py` provides `kb_server` (session: real kb-server on the sample repository),
`fake_judge` (a local OpenAI-compatible server returning `{"result": "yes", "rationale": …}`) and
`tracking_uri` (a temp `sqlite:///…/mlflow.db`).

| AC | Level | Test | What it asserts |
|---|---|---|---|
| AC-1 | unit | `test_dataset.py::test_sample_dataset_is_valid_against_the_sample_repository`, `::test_unknown_expected_document_names_case_and_document`, `::test_case_without_expected_documents_is_rejected` | every sample case has a question and ≥1 expected document that exists under `examples/sample-knowledge`; a bad case raises `DatasetError` whose message contains its id and the document |
| AC-2 | unit | `test_scorers.py::test_tool_protocol_passes_search_then_read_of_cited_document`, `::test_tool_protocol_fails_without_read`, `::test_tool_protocol_fails_when_read_document_was_not_in_search_results` | value `True` for search→read of a cited path; `False` with rationale naming the missing step |
| AC-3 | integration (real kb-server) | `test_scorers.py::test_citation_validity_passes_for_resolvable_citations`, `::test_citation_validity_lists_unresolved_citations` | `True` for real sample citations; `False` and the rationale lists the bad path and the bad anchor |
| AC-4 | unit | `test_scorers.py::test_expected_documents_read`, `::test_kb_tool_calls_counts_and_budget` | pass iff an expected document was read; count equals the number of calls; budget feedback `False` above `max_tool_calls` |
| AC-5 | integration (real kb-server, fake judge, local store) | `test_harness.py::test_evaluation_run_records_traces_and_all_assessments` | one run, one trace per case, every trace has the 5 deterministic and 3 judge assessments without errors (CLI invoked with `--agent fake --judge-base-url …`) |
| AC-6 | integration (CLI as subprocess) | `test_cli.py::test_unreachable_kb_server_exits_2_naming_url`, `::test_missing_api_key_exits_2_naming_variable` | exit code 2, stderr names the URL / `ANTHROPIC_API_KEY`, no MLflow run created |
| AC-7 | integration (docker CLI) | `test_compose.py::test_mlflow_service_only_in_evals_profile` | `docker compose config --services` lacks `mlflow`; with `--profile evals` it lists it (skipped only when `docker` is not on PATH) |
| AC-8 | docs check | `node tools/docs-check/docs-check.mjs` and `npm --prefix tools/docs-check test` (repo test `tools/docs-check/test/repo.test.mjs`) | exit 0 with the new README and links |

`./gradlew check` (with `RepositoryNeutralityTest`) must stay green with a `.venv` present.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | dataset and tests use `examples/sample-knowledge`; another repository is a `--dataset`/`--kb-url` argument; `RepositoryNeutralityTest` keeps scanning the new files (only cache folders skipped) |
| P-02 | Knowledge repositories are read-only and confined | comply | the harness only calls read tools and `/api/kb/health`; no new path-taking entry point in kb-server; the agent has no file tools (`tools=[]`) |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | no kb-server contract changes; the harness is a consumer |
| P-04 | Retrieval changes are measured | n/a | no indexing, chunking or ranking change; `RetrievalEvalTest` is untouched (the harness complements it) |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | every AC maps to a pytest or the docs check above, written before the code they test |
| P-06 | Simplicity and dependencies | comply | new language and libraries (Python, mlflow, claude-agent-sdk, pyyaml, pytest) and the optional MLflow Compose service are decided above with rejected alternatives; no Gradle or npm dependency added |
| P-07 | Observability and errors | comply | no kb-server code change; the harness reports errors as one clear stderr line with exit 2, and per-case failures land in the trace |
| P-08 | Documentation follows behaviour | comply | new `tools/agent-evals/README.md`; root README Components table, Quick start (the `evals` profile) and Development; `.env.example` gains `MLFLOW_PORT` |

## Knowledge Base Updates

- `tools/agent-evals/README.md` (new): what is measured, setup with `uv`, running against the
  sample and against another repository, the dataset format, scorers and judges, cost, MLflow UI.
- `README.md`: Components row for `tools/agent-evals`; Quick start note on
  `docker compose --profile evals up -d`; Development bullet "Agent eval" next to "Retrieval eval".
- `.env.example`: `MLFLOW_PORT`.
- Follow-up for consumer repositories (P-08): they can run the harness with their own dataset.
