# Proposal — KS-0008: Run kb-server and kb-explorer tests in CI

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

KS-0005 added the first GitHub Actions workflow, `.github/workflows/docs.yml`. It only runs the
documentation check. Nothing in CI builds or tests the two modules, so a pull request that breaks
kb-server's tests (225 JUnit tests) or kb-explorer's tests (76 `node:test` + 31 Vitest) shows a
green build. Today the tests run only when someone runs them locally or through `spec verify`.
Contributors who don't use the spec workflow get no feedback, and reviewers can't see whether a
change passes.

There is also a latent problem that CI will hit first: `kb-server/gradlew` is committed without the
executable bit (git mode `100644`). `./gradlew check` therefore fails with "Permission denied" on
Linux and macOS, including GitHub's `ubuntu-latest` runners. The kb-server Dockerfile works around
this with `chmod +x gradlew`, but the README's `cd kb-server && ./gradlew check` does not.

Running the job commands on Linux (AC-2, first attempt) found a second problem: kb-server's search
ranking depends on the operating system. `KnowledgeBaseToolsTest$Unchanged#searchWithoutRelatedToIsUnchanged`
passes on Windows and fails on Linux, because two hits with the same score come back in the other
order. The cause is that `KnowledgeIndexService.rebuild()` indexes files in the order
`Files.walk` lists them. NTFS lists them alphabetically, Linux file systems in no fixed order, and
Lucene breaks score ties by indexing order. So the same knowledge repository can rank differently
on a developer's machine, in CI and in the Docker image. CI cannot be green on Linux until this is
fixed.

## What Changes

- A new workflow runs on every push and pull request, with two independent jobs:
  - **kb-server**: sets up Java 25 and runs `./gradlew check` in `kb-server`.
  - **kb-explorer**: sets up Node 22 and runs `npm ci` and then `npm test` in `kb-explorer`.
- A failing or erroring test, or a failing install, fails its job, and so the workflow run.
- `kb-server/gradlew` becomes executable in git (mode `100755`), so `./gradlew` works on Linux and
  macOS without a `chmod`.
- kb-server indexes files in a fixed order: sorted by their repository-qualified path, whatever
  order the file system lists them in. Hits with equal scores then rank the same on every system.
  Results without ties do not change.
- A kb-server test checks the workflow file, so the jobs can't silently disappear or be made
  non-failing later.
- The README (Development) and `specs/project.md` (Tests) say that CI runs both test suites.
- Nothing is **BREAKING**. The only runtime change is the order of equally scored search hits, which
  becomes the same on every system. On Windows it does not change at all, because NTFS already lists
  files alphabetically.

## Scope

### In scope

- The new workflow file under `.github/workflows/`.
- The executable bit of `kb-server/gradlew`.
- One kb-server test class for the workflow's structure.
- The fixed indexing order in `KnowledgeIndexService.rebuild()`, and its test.
- README and `specs/project.md` sentences.

### Out of scope

- Building or publishing Docker images, releases, or deployments.
- Linting (`npm run lint`), type checking (`tsc -b`) and the production build (`vite build`) in CI.
  The goal asks for the tests. These can be added in a later ticket.
- Branch protection rules ("require the checks to pass before merging"). They are a GitHub
  repository setting, not a file in this repository.
- The documentation workflow (`docs.yml`), which stays as it is.
- Running the docs check in `spec verify` (KS-0010).

## Acceptance Criteria

- **AC-1** — Given the repository, when the workflow files under `.github/workflows/` are parsed,
  then one workflow is triggered by `push` and `pull_request` and has:
  - a job that runs `./gradlew check` with working directory `kb-server` after setting up Java 25;
  - a job that runs `npm ci` and then `npm test` with working directory `kb-explorer` after setting
    up Node 22;
  - no `continue-on-error` and no command that hides a failure (`|| true`, `set +e`);
  - only read permission on the repository contents.

  A kb-server test proves this, and it fails if a job, a command or a trigger is removed.
- **AC-2** — Given a clean Linux checkout of the change (files as git stores them, including their
  modes, and no build output or `node_modules`), when each job's commands run in a container like
  the runner (`eclipse-temurin:25-jdk` for kb-server, `node:22` for kb-explorer), then both exit 0
  and report every test passing: at least 225 kb-server tests, and 76 + 31 kb-explorer tests. The
  run log is kept in the ticket folder.
- **AC-3** — Given the same clean checkout with one deliberately failing test (one in kb-server,
  one in kb-explorer, each injected only into the throw-away copy), when the job's command runs,
  then it exits non-zero, which fails a GitHub Actions step. The run log is kept in the ticket
  folder.
- **AC-4** — Given the repository, when `git ls-files -s kb-server/gradlew` runs, then the mode is
  `100755`.
- **AC-5** — Given a knowledge repository whose files the document repository lists in one order,
  and the same files listed in the reverse order, when the index is built from each and the same
  query runs, then both return the same hits in the same order, including hits with equal scores. A
  kb-server unit test proves this. It fails before the fix whatever the operating system, because it
  reverses the listing itself.
- **AC-6** — Given the retrieval golden set (`RetrievalEvalTest`), when it runs after the change, then
  its thresholds still pass, and its metrics are recorded in verification next to the metrics before
  the change (P-04).

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server (indexing order in `KnowledgeIndexService`, two new test classes or methods, the wrapper's file mode); kb-explorer (none: CI runs its existing scripts); `.github/workflows` |
| Contracts (OpenAPI / Avro) | none |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none. Contributors see a red build when tests fail. |
| Knowledge base | README.md (Development), `specs/project.md` (Tests). kb-server/README.md if it describes CI. |

## Open Questions

- [resolved] How can it be proven before anything is pushed? → assumption: AC-2 and AC-3 run the
  exact job commands on a clean Linux copy in Docker, and AC-1 checks the workflow file. The first
  real GitHub Actions run happens when you push. Pushing is your decision, not part of this ticket,
  and the verification notes it.
- [resolved] One workflow with two jobs, or two workflows? → assumption: one workflow (`tests`) with
  two independent jobs, so that one failing module does not hide the other's result. Reversible.
- [resolved] Should the jobs run only when their module changes (path filters)? → assumption: no.
  The goal says every push and pull request, and both suites are fast (about 40 s locally).
  Reversible.
- [resolved] Fix the wrapper's mode in git or `chmod` it in CI? → assumption: in git. It is the
  real defect, it also fixes the README's `./gradlew check` for Linux and macOS users, and the
  Dockerfile's `chmod` stays harmless. Setting the mode stages it in git's index. Nothing is
  committed.
- [resolved] The Linux run showed that search ties rank by file-system order (found while
  implementing T-4). Fix it here or in a separate ticket? → Here: CI cannot pass on Linux without
  it, and the fix is one sort in `rebuild()`. This amendment reopened the proposal for approval,
  because the approved scope excluded runtime changes.
