# Knowledge Server — project guide for the spec workflow

The `spec-*` skills and the spec-reviewer read this file for what is specific to this repository.

## Where to read first

- `README.md`: what the two components do, Docker Compose, configuration (`KB_REPO_*`), MCP clients
  and the retrieval eval.
- `kb-server/README.md`: purpose, architecture (retrieval engine, MCP wiring, limits, code map),
  the MCP tools, relations, the REST API, run and configuration. `kb-explorer/README.md`: the same
  structure for the UI.
- Architecture policies: `specs/policies/architecture-policies.md` (P-01 … P-08).
- The oms repository documents how it uses the server: `oms-knowledge-base/tools/knowledge-server.md`
  and `tools/retrieval-evals/oms-golden-queries.yaml`. They are useful context, but nothing
  OMS-specific belongs here (P-01).

## Structure and closest examples

- **kb-server** (Java, Spring Boot, Gradle), packages under `io.kbserver`:
  - `api` (REST), `tools` (MCP tools), `docs` (document model and parsing), `index` (BM25 and
    semantic index), `kb` (knowledge repositories);
  - configuration in `src/main/resources`.
- **kb-explorer** (React, Vite, Tailwind): `src/components`, `src/okf` (sidebar, search, links,
  status logic, each with its own `*.test.ts`), `src/services/api.ts` (REST client).
- **Closest examples:**
  - a new MCP tool: an existing tool class in `io.kbserver.tools` and its test;
  - a sidebar or search behaviour in kb-explorer: `src/okf/sidebar.ts` with `sidebar.test.ts`;
  - several repositories: `repositoryForest`.
- Sample data for tests and demos: `examples/sample-knowledge` (a fictional lending library).

## Contracts and code generation

There is no code generation. The contracts are the MCP tool names, parameters and descriptions, the
`kb://` resource URIs and the REST responses (P-03). Change them additively.

## Tests

- **kb-server:**
  - JUnit 5 and Spring Boot Test in `kb-server/src/test/java/io/kbserver/…`.
  - One class: `cd kb-server && ./gradlew test --tests 'io.kbserver.<package>.<Class>'`.
  - Reports go to `kb-server/build/test-results/test/TEST-*.xml`.
  - `RepositoryNeutralityTest` guards P-01: no name of the old project, and no trading-domain identifiers in fixtures (tests use the lending library of `examples/sample-knowledge`).
  - `RetrievalEvalTest` measures retrieval (P-04). Run it against another repository with
    `-Pkb.eval.repository=<name>=<dir> -Pkb.eval.golden=<file>`.
- **kb-explorer:** `cd kb-explorer && npm test`. It runs `node --test` over `src/**/*.test.ts`, then
  vitest through `scripts/run-vitest.mjs`. One file: `npx vitest run src/okf/sidebar.test.ts`.
- **Documentation:** `node tools/docs-check/docs-check.mjs` checks the README structure, the SVG
  diagrams, relative links, retired terms, the MCP tool table against the `@Tool` names and the
  stated ports against the configuration; `npm --prefix tools/docs-check test` runs its tests. CI
  (`.github/workflows/docs.yml`) runs both, and so does `spec verify`: module `docs-check` in
  `specs/config.json`, which kb-server and kb-explorer list in `impacts`. A change to a tool or a port updates the README in the
  same ticket (P-08).
- **CI:** `.github/workflows/tests.yml` runs `./gradlew check` (kb-server) and `npm ci` + `npm test`
  (kb-explorer) on every push and pull request; `CiWorkflowTest` guards its jobs, commands and
  triggers.

## Correctness hazards to check in review

- Path traversal and links escaping a repository (P-02).
- A tool or endpoint shape changed incompatibly (P-03).
- Search quality: chunk boundaries, tokenisation of ids and code identifiers, ranking ties (P-04).
- Several repositories: document paths keep the `<repository>/` prefix, and a missing repository
  directory is reported as unavailable rather than failing the server.
- Windows paths and line endings in the indexed Markdown.
