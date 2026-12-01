# Knowledge Server Architecture Policies

These are the rules every spec ticket in this repository is designed against (`design.md` → Policy
Compliance) and verified against (`verification.md` → Policy Review). They condense the conventions
of kb-server and kb-explorer (READMEs, tests and existing code) into checkable statements.

Each policy has a **Rule**, a **Why** and a **Check**. `auto` rules live in
[`rules.json`](rules.json) and run in `spec check` / `spec verify`. `review` questions are answered
by the agent and by the independent spec-reviewer.

Status vocabulary: in design, `comply` · `n/a` · `exception`; in verification, `PASS` · `N/A` ·
`EXCEPTION`. An `exception` always needs a justification and forces human approval of the design.

Headings must stay in the form `### P-NN — Title`: the spec CLI parses them.

---

## Product

### P-01 — The server knows no particular knowledge repository

- **Rule:** nothing in kb-server or kb-explorer names a particular repository, domain or project.
  Knowledge repositories are configuration (`KB_REPO_*`, `kb.repositories`). Examples and tests use
  the sample repository in `examples/sample-knowledge`.
- **Why:** the server is general-purpose, and one hard-coded name ties it to a single user.
- **Check:** auto, through `RepositoryNeutralityTest` in `./gradlew check`; review.

### P-02 — Knowledge repositories are read-only and confined

- **Rule:** the server never writes into a knowledge repository. Every document path from a request
  (MCP tool argument, REST path, `kb://` resource) is resolved inside a configured repository, and
  `..`, absolute paths and links that escape it are refused.
- **Why:** an MCP tool reachable by an agent must not become a way to read or change arbitrary
  files.
- **Check:** review (a test per new path-taking entry point).

### P-03 — MCP tools, resources and REST endpoints evolve compatibly

- **Rule:** tool names, parameter names and their meaning, `kb://` URIs, citation paths
  (`<repository>/<path>`) and REST response fields stay stable. Changes are additive (new optional
  parameters or fields). A rename or removal is **BREAKING** and named in the proposal.
- **Why:** assistants, `.mcp.json` registrations and saved citations in other repositories depend
  on them.
- **Check:** review.

### P-04 — Retrieval changes are measured

- **Rule:** a change to indexing, chunking, ranking or search parameters runs the retrieval eval
  (`RetrievalEvalTest`, recall@5 and MRR over the golden queries). The result before and after is
  recorded in verification.md. The floors in the test are not lowered to make a change pass.
- **Why:** search quality regresses silently; the golden set is the only objective measure.
- **Check:** auto (the eval's floors in `./gradlew check`); review for the recorded numbers.

## Quality

### P-05 — Test first, every acceptance criterion is proven by an automated test

- **Rule:** each AC maps to at least one automated test written before the implementation is
  complete: JUnit 5 and Spring Boot Test in kb-server; `node --test` / vitest in kb-explorer.
  Production code changes come with test changes in the same module.
- **Why:** an AC without a test is an opinion.
- **Check:** review.

### P-06 — Simplicity and dependencies

- **Rule:** implement the smallest change that meets the acceptance criteria. No new library
  (Gradle or npm) or infrastructure component without a decision in design.md (Alternatives &
  Decisions) stating what was rejected and why.
- **Why:** every dependency is a long-term cost.
- **Check:** review.

### P-07 — Observability and errors

- **Rule:** kb-server logs through SLF4J with no `System.out` or `printStackTrace`. REST errors are
  RFC 7807 Problem+JSON. MCP tools return a tool error with a clear message rather than throwing.
- **Why:** an agent can only recover from an error it can read.
- **Check:** auto `R01`; review.

### P-08 — Documentation follows behaviour

- **Rule:** a change to configuration, tools, endpoints or the UI updates the README of the module
  (and the root README for configuration) in the same ticket. If the change affects how a consumer
  repository runs the server, note it in that ticket's follow-ups.
- **Why:** the READMEs are how other repositories set the server up.
- **Check:** review.
