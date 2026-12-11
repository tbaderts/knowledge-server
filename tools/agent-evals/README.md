# agent-evals

Evaluate how a coding agent uses kb-server (KS-0011). The [retrieval
eval](../../kb-server/README.md#testing) measures the index: are the right sections in the top 5?
This tool measures the agent on top of it. Claude answers the questions of a dataset with kb-server's
MCP tools and nothing else, [MLflow](https://github.com/mlflow/mlflow) records every run as a trace,
and code checks and LLM judges score it. Use it before and after a change to tool descriptions,
answer formats or retrieval, to see whether agents get better or worse.

## What is scored

| Score | Kind | Passes when |
|---|---|---|
| `tool_protocol` | code | the agent called `searchKnowledgeBase`, then read a document that search returned (`readKnowledgeBase` without an error) |
| `citation_validity` | code | the answer cites at least one `repository/path#anchor`, and every citation reads on kb-server |
| `expected_documents_read` | code | the agent read at least one of the case's `expected_documents` (a read that returned an error does not count) |
| `kb_tool_calls` | code | (a number) knowledge-base tool calls in the run |
| `kb_tool_calls_within_budget` | code | `kb_tool_calls` ≤ the case's `max_tool_calls` (default 8) |
| `correctness` | LLM judge | the answer states every `expected_facts` entry and contradicts none |
| `relevance` | LLM judge | the answer addresses the question that was asked |
| `groundedness` | LLM judge | every claim in the answer is supported by the sections the agent read (no reads: `no`) |

The run's metrics are the means: the pass rate of each check, and the average number of tool calls.
A low score is a result, not an error: the command exits 0 whenever the run is recorded.

The agent is Claude through the [Claude Agent SDK](https://github.com/anthropics/claude-agent-sdk-python),
connected to `<kb-url>/mcp`. It has no file, shell or web tools and loads no user or project
settings, so the knowledge base is its only source. Its system prompt only asks it to use the
knowledge base tools and cite `repository/path#anchor`: how it searches and reads is left to kb-server's
own tool descriptions, which is what the eval measures.

## Usage

Requires [uv](https://docs.astral.sh/uv/) and a running kb-server with streamable HTTP (Docker
Compose, or `./gradlew bootRun --args='--spring.profiles.active=dev'`).

```bash
cd tools/agent-evals
uv sync

# Where MLflow writes: the Compose service (docker compose --profile evals up -d) ...
export MLFLOW_TRACKING_URI=http://localhost:5000
# ... or leave it unset to write to a local store in this folder (open it with: uv run mlflow ui)

export ANTHROPIC_API_KEY=...        # the agent and the default judge model
uv run agent-evals                  # the sample dataset against http://localhost:8091
uv run agent-evals --limit 3        # a cheap pilot first
```

Then open the experiment `kb-agent-evals` in the MLflow UI: the run holds the metrics, and its
Traces tab shows every case with its tool calls and each score's rationale.

| Option | Default | |
|---|---|---|
| `--dataset` | `datasets/sample.yaml` | the questions to ask (format below) |
| `--kb-url` | `$KB_URL` or `http://localhost:8091` | kb-server; MCP at `<url>/mcp` |
| `--agent` | `claude` | `fake`: a scripted overview-search-read agent, no model; checks a setup for free |
| `--agent-model` | `claude-sonnet-5-5` | the Claude model under test |
| `--judge-model` | `$JUDGE_MODEL` or `anthropic:/claude-sonnet-5-5` | an MLflow model URI, e.g. `openai:/<model>` |
| `--judge-base-url` | `$JUDGE_BASE_URL` | send judge calls to an OpenAI-compatible endpoint |
| `--experiment` | `kb-agent-evals` | MLflow experiment |
| `--max-budget-usd` | `0.5` | spending limit per case for the agent |
| `--limit` | all cases | evaluate only the first N cases |

Exit codes: `0` the run was recorded, `2` a check before the run failed (kb-server not reachable,
`ANTHROPIC_API_KEY` or the judge's key missing, invalid dataset) and nothing ran, `1` the run
failed.

**Cost.** Each case is one agent conversation (a few model turns with tool results) and three judge
calls. Agent runs vary from run to run: compare pass rates over the whole dataset, and run twice
before trusting a small difference.

## Your own knowledge repository

Write a dataset next to your repository and point the harness at the kb-server that serves it:

```bash
uv run agent-evals --kb-url http://localhost:8091 --dataset ../../../handbook/agent-evals.yaml
```

The format is described at the top of [`datasets/sample.yaml`](datasets/sample.yaml):

```yaml
cases:
  - id: loan-states                       # unique: lower-case letters, digits and dashes
    question: "What states can a loan be in, and which of them are terminal?"
    expected_documents: [sample/concepts/loan-lifecycle.md]   # citations without an anchor
    expected_facts:
      - "A loan is ACTIVE, OVERDUE, RETURNED or LOST."
    max_tool_calls: 8                     # optional
```

Every expected document is checked on kb-server before the run starts.

## Tests

```bash
cd kb-server && ./gradlew bootJar     # the tests start this jar on the sample repository
cd ../tools/agent-evals && uv run pytest
```

The tests call no model: a scripted agent replays tool calls against a real kb-server (started from
the jar on a free port, BM25 only; set `KB_URL` to use one that already serves the sample as
`sample`), and a local fake endpoint answers the judges. The Compose test needs `docker` on the PATH.

| File | Covers |
|---|---|
| `tests/test_dataset.py` | dataset validation |
| `tests/test_agent.py` | `ClaudeAgent` on scripted Agent SDK messages: tool calls, errors, options |
| `tests/test_tracing.py` | a run becomes an AGENT span with one TOOL span per call |
| `tests/test_scorers.py` | the code checks, citations against the real kb-server |
| `tests/test_judges.py` | the judges reach the judge model; groundedness without reads |
| `tests/test_cli.py` | the checks before a run and exit code 2 |
| `tests/test_harness.py` | a whole run: one trace per case, every score recorded |
| `tests/test_compose.py` | the MLflow service exists only under the `evals` profile |

## Layout

| Path | |
|---|---|
| `agent_evals/cli.py` | the `agent-evals` command: checks, then `mlflow.genai.evaluate` |
| `agent_evals/agent.py` | `ClaudeAgent` (Agent SDK) and the scripted agents |
| `agent_evals/tracing.py` | turns an agent run into an MLflow trace |
| `agent_evals/scorers.py`, `judges.py` | the code checks and the LLM judges |
| `agent_evals/kb.py`, `dataset.py` | kb-server client (health, MCP read), dataset loading |
| `datasets/sample.yaml` | the dataset for `examples/sample-knowledge` |
