# Tasks — KS-0011: Evaluate agent interaction with MLflow judges

> **Stage 3 of 3 — the executable plan.** The implement stage works top to bottom and ticks each
> box only when its `verify:` check passes.

## Tasks

- [x] **T-1** Skip Python cache folders in the neutrality scan and gitignore them (AC-5)
  - files: kb-server/src/test/java/io/kbserver/RepositoryNeutralityTest.java, .gitignore
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.RepositoryNeutralityTest'` passes
- [x] **T-2** Scaffold the uv project with the dependencies, the package and the test fixtures (real kb-server, fake judge, temp tracking store) (AC-3, AC-5)
  - files: tools/agent-evals/pyproject.toml, tools/agent-evals/uv.lock, tools/agent-evals/agent_evals/__init__.py, tools/agent-evals/tests/conftest.py, tools/agent-evals/tests/test_fixtures.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_fixtures.py` passes (kb-server health answers, fake judge answers)
- [x] **T-3** Write the dataset tests, then the dataset loader and the sample dataset (AC-1)
  - files: tools/agent-evals/tests/test_dataset.py, tools/agent-evals/agent_evals/dataset.py, tools/agent-evals/datasets/sample.yaml
  - verify: `cd tools/agent-evals && uv run pytest tests/test_dataset.py` passes
- [x] **T-4** Write the kb client and the agent model (ToolCall, AgentRun, ScriptedAgent) and the tracing of a run into AGENT and TOOL spans (AC-2, AC-5)
  - files: tools/agent-evals/agent_evals/kb.py, tools/agent-evals/agent_evals/agent.py, tools/agent-evals/agent_evals/tracing.py, tools/agent-evals/tests/test_tracing.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_tracing.py` passes (one TOOL span per call, in order, bare tool names)
- [x] **T-5** Write the tool_protocol tests, then the scorer (AC-2)
  - files: tools/agent-evals/tests/test_scorers.py, tools/agent-evals/agent_evals/scorers.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_scorers.py -k tool_protocol` passes
- [x] **T-6** Write the citation_validity tests against the real kb-server, then the scorer (AC-3)
  - files: tools/agent-evals/tests/test_scorers.py, tools/agent-evals/agent_evals/scorers.py, tools/agent-evals/agent_evals/kb.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_scorers.py -k citation_validity` passes
- [x] **T-7** Write the expected_documents_read and kb_tool_calls tests, then the scorers (AC-4)
  - files: tools/agent-evals/tests/test_scorers.py, tools/agent-evals/agent_evals/scorers.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_scorers.py -k "expected_documents or kb_tool_calls"` passes
- [x] **T-8** Write the LLM judges (correctness, relevance, groundedness) and the ClaudeAgent (AC-5)
  - files: tools/agent-evals/agent_evals/judges.py, tools/agent-evals/agent_evals/agent.py, tools/agent-evals/tests/test_judges.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_judges.py` passes (each judge returns yes/no from the fake judge; groundedness returns no without reads and without a model call)
- [x] **T-9** Write the CLI preflight tests, then the CLI (health, credentials, dataset, exit codes) (AC-6)
  - files: tools/agent-evals/tests/test_cli.py, tools/agent-evals/agent_evals/cli.py, tools/agent-evals/pyproject.toml
  - verify: `cd tools/agent-evals && uv run pytest tests/test_cli.py` passes
- [x] **T-10** Write the end-to-end evaluation test, then wire mlflow.genai.evaluate into the CLI (AC-5)
  - files: tools/agent-evals/tests/test_harness.py, tools/agent-evals/agent_evals/cli.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_harness.py` passes
- [x] **T-11** Write the Compose profile test, then add the mlflow service and MLFLOW_PORT (AC-7)
  - files: tools/agent-evals/tests/test_compose.py, docker-compose.yml, .env.example
  - verify: `cd tools/agent-evals && uv run pytest tests/test_compose.py` passes and is not skipped
- [x] **T-12** Write the agent-evals README and update the root README (AC-8)
  - files: tools/agent-evals/README.md, README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0 and `npm --prefix tools/docs-check test` passes
- [x] **T-13** Run the whole Python suite and kb-server check with a .venv present (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7)
  - files: none
  - verify: `cd tools/agent-evals && uv run pytest` passes and `cd kb-server && ./gradlew check` passes
- [x] **T-14** Run spec verify (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7, AC-8)
  - files: none
  - verify: `node specs/tools/spec.mjs verify KS-0011` exits 0

- [x] **T-15** Write an offline ClaudeAgent test (scripted SDK messages), then keep partial tool calls when the SDK fails (AC-5)
  - files: tools/agent-evals/tests/test_agent.py, tools/agent-evals/agent_evals/agent.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_agent.py` passes
- [x] **T-16** Do not count failed reads in tool_protocol and expected_documents_read; reject --limit below 1 (AC-2, AC-4, AC-6)
  - files: tools/agent-evals/tests/test_scorers.py, tools/agent-evals/tests/test_cli.py, tools/agent-evals/agent_evals/scorers.py, tools/agent-evals/agent_evals/cli.py
  - verify: `cd tools/agent-evals && uv run pytest tests/test_scorers.py tests/test_cli.py` passes
- [x] **T-17** Name MLFLOW_PORT in the root README's Configuration paragraph (AC-8)
  - files: README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-18** Re-run everything: full pytest, kb-server check with --rerun of the tests, spec verify (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7, AC-8)
  - files: none
  - verify: `uv run pytest` passes, `./gradlew cleanTest check` passes and `node specs/tools/spec.mjs verify KS-0011` exits 0

## Notes

- The Python tests need the kb-server jar: `cd kb-server && ./gradlew bootJar` before T-2.
- A live pilot run (real agent and judge, 2–3 cases) is done at verify only if `ANTHROPIC_API_KEY`
  is available; otherwise it is reported as not run.
- T-15 to T-18 were added after the independent review at verify (one major finding: ClaudeAgent
  had no test; minor ones on failed reads, --limit, a partial run on SDK errors and the README).
