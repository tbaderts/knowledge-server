# Design — KS-0008: Run kb-server and kb-explorer tests in CI

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- `.github/workflows/docs.yml` (KS-0005) is the only workflow. It runs on `push` and
  `pull_request` with `permissions: contents: read`, uses `actions/checkout@v4` and
  `actions/setup-node@v4` (Node 22), and runs the docs check. It is the closest example, and the new
  workflow follows its layout.
- kb-server builds with the Gradle 9.7.0 wrapper and a Java 25 toolchain (`build.gradle:11-12`).
  `kb-server/gradlew` is stored with LF line endings (`.gitattributes`, `eol=lf`) but git mode
  `100644`. `kb-server/Dockerfile:6` works around this with `chmod +x gradlew`.
- The kb-server tests need nothing external: embeddings are off in `application-test.yml`, and the
  OTLP test uses an in-process `MockOtlpReceiver`. `RepositoryNeutralityTest` walks the repository
  from `..`, so the job must check out the whole repository, which `actions/checkout` does.
- kb-explorer: `package-lock.json` is lockfileVersion 3. `npm test` runs
  `node --test "src/**/*.test.ts"`, then `scripts/run-vitest.mjs`, which on Linux is a plain
  `vitest run`. The Dockerfile builds on `node:22-alpine`.
- SnakeYAML is already a kb-server dependency (`build.gradle:37`), so a test can parse the workflow.
- Baseline: kb-server 226 tests (after KS-0007), kb-explorer 76 `node:test` + 31 Vitest.
- `KnowledgeIndexService.rebuild()` (`KnowledgeIndexService.java:126-175`) indexes
  `documentRepository.findAllDocFiles()` in the order returned. That method
  (`DocumentRepository.java:245-257`) collects `Files.walk` output unsorted, while `listAll` sorts by
  path. Lucene's `TopDocs` break score ties by document number, which is the indexing order. On
  Linux this changed the order of two tied hits in
  `KnowledgeBaseToolsTest$Unchanged#searchWithoutRelatedToIsUnchanged`.
- Retrieval baseline before the fix (`RetrievalEvalTest`, sample repository, 2026-12-11): 13
  queries, recall@5 1.000, MRR 0.885 (floors 1.0 / 0.8).

## Approach

### 1. The workflow `.github/workflows/tests.yml`

```yaml
# Module tests (KS-0008): kb-server `./gradlew check`, kb-explorer `npm ci` and `npm test`.
# A failing test fails its job. CiWorkflowTest (kb-server) checks this file's structure.
name: tests

on:
  push:
  pull_request:

permissions:
  contents: read

jobs:
  kb-server:
    runs-on: ubuntu-latest
    defaults:
      run:
        working-directory: kb-server
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: temurin
          java-version: '25'
          cache: gradle
      - run: ./gradlew check
      - if: failure()
        uses: actions/upload-artifact@v4
        with:
          name: kb-server-test-reports
          path: kb-server/build/reports/tests/
  kb-explorer:
    runs-on: ubuntu-latest
    defaults:
      run:
        working-directory: kb-explorer
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with:
          node-version: '22'
          cache: npm
          cache-dependency-path: kb-explorer/package-lock.json
      - run: npm ci
      - run: npm test
```

- Two jobs run in parallel, so a failure in one module does not hide the other's result.
- `setup-java`'s `cache: gradle` and `setup-node`'s `cache: npm` keep reruns fast. Caching never
  changes the outcome.
- On failure, the kb-server HTML test report is uploaded, so the failing test can be read without
  rerunning. That step only runs after a failure and does not affect the job's result.
- GitHub runs `run:` steps with `bash -e`, so a non-zero exit fails the step and the job.

### 2. The executable wrapper

`git update-index --chmod=+x kb-server/gradlew` sets mode `100755` in the index. The file's content
is unchanged. The change appears in `git diff --cached` and is committed with the ticket.

### 3. `io.kbserver.CiWorkflowTest`

- It reads `../.github/workflows/tests.yml` (the same way `RepositoryNeutralityTest` reaches the
  repository root) with SnakeYAML.
- A package-private static `problems(Map<String, Object> workflow)` returns readable problems.
  - The triggers include `push` and `pull_request`. SnakeYAML reads the YAML 1.1 key `on` as
    Boolean `true`, so both forms are accepted.
  - `permissions` equals `{contents: read}`.
  - The job `kb-server` has working directory `kb-server` (from `defaults.run.working-directory` or
    the step's own `working-directory`). A `setup-java` step with `java-version` `25` comes before a
    step whose `run` is `./gradlew check`.
  - The job `kb-explorer` has working directory `kb-explorer`. A `setup-node` step with
    `node-version` `22` comes before `npm ci`, and `npm ci` comes before `npm test`.
  - No job or step has `continue-on-error`. No `run` contains `|| true`, `set +e` or `exit 0`.
- Test methods:
  - `workflowRunsBothModuleSuites`: `problems(actual file)` is empty.
  - `problemsAreReportedForEachBreakingEdit`: each mutation of a deep copy of the parsed file yields
    a problem naming it. The mutations are: remove the `kb-server` job; remove `npm ci`; remove the
    `pull_request` trigger; `continue-on-error: true` on a step; `./gradlew check || true`; Java 21;
    `permissions: write-all`; `npm test` before `npm ci`.

### 4. Linux runs in Docker (AC-2, AC-3)

`specs/changes/KS-0008-…/ci-linux-run.sh` (kept in the ticket folder, run from Git Bash):

1. **Snapshot.** A short Python step writes `snapshot.tar` from `git ls-files --cached --others
   --exclude-standard`. It uses the working-tree content with the line endings git commits (LF, except
   for `eol=crlf` files) and the index mode, so files marked `100755` are executable. It excludes `build/`, `node_modules/` and `.kb-index/`. A Windows bind mount would
   lose the modes, so the tar is extracted inside the container.
2. **kb-server.** `docker run eclipse-temurin:25-jdk` runs, in the extracted copy, exactly the job's
   command, `./gradlew check`, with no `chmod`. The container runs as root: a file without an execute
   bit cannot be run as root either, so the mode is still tested. It then prints the JUnit totals
   from `build/test-results/test/*.xml`.
3. **kb-explorer.** `docker run node:22` (Debian, glibc like `ubuntu-latest`) runs `npm ci && npm
   test`.
4. **Must fail.** Both again, each with one injected failing test in the throw-away copy:
   `src/test/java/io/kbserver/CiMustFailTest.java` (`fail(...)`) and `src/ci-must-fail.test.ts`
   (`assert.fail`). The run expects a non-zero exit code.

The output goes to `ci-linux-run.log` in the ticket folder. `evidence/` is reserved for the
`spec verify` tool.

### 5. Fixed indexing order (AC-5, AC-6)

`rebuild()` sorts the files it indexes by their repository-qualified relative path before chunking:

```java
List<Path> files = documentRepository.findAllDocFiles().stream()
        .filter(f -> !DocumentFileUtils.isReserved(f))
        .sorted(Comparator.comparing(documentRepository::relativize))
        .toList();
```

- The order is then independent of the file system. Equal scores rank by path, the same as on
  Windows today, so Windows results do not change.
- `findAllDocFiles` itself stays unsorted. Its other caller, `ConceptLinks`, does not depend on
  order. The index is the place where order matters.
- New test `io.kbserver.index.IndexOrderTest#tiedHitsRankTheSameWhateverTheListingOrder`:
  1. Write three documents with identical text, so they tie on BM25.
  2. Build one index from a `DocumentRepository` subclass that returns `findAllDocFiles()` as listed,
     and one from a subclass that returns it reversed.
  3. Assert that both return the same hit paths in the same order, at least three hits.
- Before the fix, the reversed index returns the reversed order, so the test fails on every system.
- `RetrievalEvalTest` is run after the fix, and its metrics are compared with the baseline in
  Context (P-04).

### 6. Documentation

- README "Development": one bullet saying that the `tests` workflow runs both suites on every push
  and pull request.
- `specs/project.md` Tests: one sentence about the new workflow.

| What Changes (proposal) | Where |
|---|---|
| Workflow with two jobs | `.github/workflows/tests.yml` |
| Failing test fails the run | `run:` steps under `bash -e`; no `continue-on-error`; proven by `ci-linux-run.sh` |
| Executable wrapper | git mode of `kb-server/gradlew` |
| Workflow guard test | `kb-server/src/test/java/io/kbserver/CiWorkflowTest.java` |
| Docs | `README.md`, `specs/project.md` |
| Fixed indexing order | `KnowledgeIndexService.rebuild()`; `IndexOrderTest` |

## Contract Changes

None — no tool, resource or REST change.

## Data & Persistence

None.

## Events & Messaging

None.

## Domain, State & Orchestration

None — build infrastructure only.

## Alternatives & Decisions

- **Decision: one workflow with two parallel jobs.** Rejected: one job running both suites one
  after the other (slower, and a kb-server failure would hide kb-explorer's result); and two
  workflow files (duplicated triggers and permissions).
- **Decision: fix the wrapper's mode in git.** Rejected: `chmod +x gradlew` in the workflow or
  `bash ./gradlew`. Both leave `./gradlew check` broken for Linux and macOS contributors.
- **Decision: guard the workflow with a kb-server JUnit test.** It runs in `spec verify` and in the
  new workflow itself. Rejected: a docs-check rule (that tool checks documentation, and it is not
  part of `spec verify` until KS-0010); or no guard (a later edit could quietly drop a job or add
  `continue-on-error`).
- **Decision: prove behaviour in Docker before pushing.** The images match the runner closely: the
  same JDK distribution and major version, the same Node major version, and Linux/glibc. Rejected:
  `act` (not installed, and it also needs Docker), and pushing a branch, which is the user's
  decision.
- **Decision: sort in `rebuild()`, by repository-qualified path.** Rejected:
  - sorting inside `findAllDocFiles` (the test could not show the index's independence from it);
  - a score-then-path `Sort` on every query (costs every search, and fused RRF ranks would still
    follow the input order).
- **Decision: fix the ordering in this ticket** (approved amendment): CI on Linux cannot pass
  without it.
- **No new dependency:** SnakeYAML is already declared. The upload step uses the official
  `actions/upload-artifact`.

## Risks & Mitigations

- **The Docker image differs from `ubuntu-latest`** (for example, the Temurin 25 patch level).
  Mitigation: same vendor and major version; the first push shows the real run, as stated in
  verification.
- **Platform-specific npm optional dependencies** (rollup and esbuild binaries) missing from a
  lock file written on Windows. Mitigation: AC-2 runs `npm ci` on Linux from the committed lock
  file.
- **`RepositoryNeutralityTest` scans files that exist only in CI.** Checkout creates no extra
  files, and the setup actions write outside the repository. Mitigation: the Docker run executes
  the whole `check`, including that test.
- **Another session's uncommitted files end up in the snapshot.** Mitigation: the snapshot is the
  working tree that will be committed. Files of other tickets do not affect the outcome, and the
  log lists the snapshot's file count.

## Test Strategy

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | unit (repository file) | `io.kbserver.CiWorkflowTest#workflowRunsBothModuleSuites`, `io.kbserver.CiWorkflowTest#problemsAreReportedForEachBreakingEdit` | The real workflow has both jobs, commands, order, triggers and read-only permissions, and nothing hides failures. Each breaking edit is detected. |
| AC-2 | system (Docker, Linux) | `ci-linux-run.sh` → `ci-linux-run.log` | `./gradlew check` exits 0 with ≥ 225 tests and 0 failures; `npm ci && npm test` exits 0 with 76 + 31 passing; no `chmod` used |
| AC-3 | system (Docker, Linux) | `ci-linux-run.sh` (must-fail part) → `ci-linux-run.log` | With one injected failing test, each job command exits non-zero |
| AC-5 | unit | `io.kbserver.index.IndexOrderTest#tiedHitsRankTheSameWhateverTheListingOrder` | Indexes built from forward and reversed listings return identical hit order for a query with tied scores |
| AC-6 | evaluation | `io.kbserver.index.RetrievalEvalTest` | Thresholds pass; recall@5 and MRR after the fix recorded next to the baseline (1.000 / 0.885) |
| AC-4 | command | `git ls-files -s kb-server/gradlew` (recorded in verification) | mode `100755` |

## Policy Compliance

<!-- For every policy in specs/policies/architecture-policies.md: Status is `comply`, `n/a` or
     `exception`. For comply, say *how* briefly. n/a and exception need a justification. Any
     exception forces human approval of this design. -->

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | The workflow and test name no knowledge repository; `RepositoryNeutralityTest` keeps scanning the new files. |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path-taking entry point. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No tool, resource or REST change. |
| P-04 | Retrieval changes are measured | comply | The indexing order changes tie order only. `RetrievalEvalTest` metrics before (recall@5 1.000, MRR 0.885) and after are recorded in verification. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | `CiWorkflowTest` is written first and fails because the workflow file does not exist yet. The Docker runs prove behaviour (AC-2, AC-3). |
| P-06 | Simplicity and dependencies | comply | No new dependency (SnakeYAML is declared already). Official GitHub actions only. The smallest workflow that meets the goal. |
| P-07 | Observability and errors | n/a | The runtime change (index order) adds no error path or log. On failure, CI uploads the test reports so the failing test is visible. |
| P-08 | Documentation follows behaviour | comply | `README.md` Development and `specs/project.md` Tests mention the workflow. docs-check must stay at 0 errors. |

## Knowledge Base Updates

- `README.md` (Development) and `specs/project.md` (Tests): one sentence each about the `tests` workflow.
