# Verification — KS-0008: Run kb-server and kb-explorer tests in CI

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | One workflow on `push` and `pull_request`; kb-server job runs `./gradlew check` after Java 25; kb-explorer job runs `npm ci` then `npm test` after Node 22; nothing hides failures; read-only permissions | `io.kbserver.CiWorkflowTest#workflowRunsBothModuleSuites` and `#problemsAreReportedForEachBreakingEdit` passed in the latest `spec verify` (evidence/kb-server-1.log, JUnit XML). The second test checks that 17 breaking edits are each reported: either job removed, `npm ci` or `npm test` removed, either trigger removed or filtered to some branches, `continue-on-error`, `\|\| true`, Java 21, distribution removed, `write-all`, `npm test` before `npm ci`, the working directory removed, and an `if:` on a job or a command. Before the workflow existed, both failed with "workflow missing" (T-1) | PASS |
| AC-2 | On a clean Linux copy both job commands exit 0, with ≥ 225 kb-server tests and 76 + 31 kb-explorer tests passing | `ci-linux-run.log` (2026-12-11T14:58:51Z, after the review fixes). The snapshot has 325 files with git's modes and committed line endings: 37 files stored with LF instead of the working tree's CRLF, and `gradlew.bat` kept as CRLF. `gradlew` is `-rwxr-xr-x`, with no `chmod`. `eclipse-temurin:25-jdk` (OpenJDK 25.0.5.1): `./gradlew check` BUILD SUCCESSFUL, exit 0, JUnit tests=229 failures=0 errors=0 skipped=1. The skip is `ConceptRelationsTest`'s assumption that it runs on a case-insensitive file system, which Linux is not. `node:22` (v22.24.0): `npm ci && npm test` exit 0, 76/76 node:test and 31/31 Vitest | PASS |
| AC-3 | With one injected failing test, each job command exits non-zero | `ci-linux-run.log`: kb-server with `CiMustFailTest` reports "230 tests completed, 1 failed", BUILD FAILED, exit 1. kb-explorer with `src/ci-must-fail.test.ts` reports `# fail 1`, exit 1. GitHub runs `run:` steps with `bash -e`, so a non-zero exit fails the step and the job | PASS |
| AC-4 | `kb-server/gradlew` has git mode 100755 | `git ls-files -s kb-server/gradlew` → `100755 23d15a93… 0 kb-server/gradlew`. Staged in the index; nothing committed | PASS |
| AC-5 | Forward and reversed file listings give identical hit order, ties included | `io.kbserver.index.IndexOrderTest#tiedHitsRankTheSameWhateverTheListingOrder` passed (latest `spec verify`). Before the fix it failed: the reversed listing returned `c, b, a` instead of `a, b, c` (T-4). On Linux, `KnowledgeBaseToolsTest$Unchanged#searchWithoutRelatedToIsUnchanged` failed before the fix (first Linux run) and passes after it (14:50Z run) | PASS |
| AC-6 | Golden set passes; metrics before and after recorded | `io.kbserver.index.RetrievalEvalTest` passed in `spec verify`. Metric lines in `retrieval-eval.log`: before the fix, 13 queries, recall@5 1.000, MRR 0.885; after the fix (15:02:33Z), 13 queries, recall@5 1.000, MRR 0.885 (floors 1.0 / 0.8). Unchanged: no golden query depends on the order of tied hits | PASS |

## Goal Assessment

Met for what can be proven before a push. The Goal asked for GitHub Actions jobs that run
`./gradlew check` in kb-server and `npm ci` and `npm test` in kb-explorer on every push and pull
request, so that a failing test fails the build.
- The workflow exists, and `CiWorkflowTest` guards its structure (AC-1).
- The exact commands pass on Linux images that match the runner (AC-2).
- They fail when a test fails (AC-3).

Running on Linux found two defects that would have made the first CI run red, and both are fixed:
- The Gradle wrapper was not executable (AC-4).
- Search ties ranked by file-system order (AC-5, AC-6).

Remaining gap: no real GitHub Actions run has happened yet. It needs a push, which is the
requester's decision. Things only the real runner can show:
- that the action versions resolve;
- that the cache keys work;
- that `ubuntu-latest`'s Temurin 25 patch level behaves like the image's.

Left out on purpose: linting, type checking, the production build, Docker images, and branch
protection (a repository setting).

## Policy Review

<!-- For each policy: PASS, N/A (with reason) or EXCEPTION (only if the design declared it).
     Answer the policy's review questions against the actual diff
     (`git diff $(git merge-base main HEAD)`), not against the design. -->

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | The workflow, scripts and tests name no knowledge repository. `RepositoryNeutralityTest` passes on the new files and caught one wording in the new comment, which was reworded. |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path-taking entry point changed. The index sorts files it already found. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | No tool, resource or REST shape changed. Only the order of equally scored hits is now the same on every system. |
| P-04 | Retrieval changes are measured | PASS | `RetrievalEvalTest` before and after: recall@5 1.000 / 1.000, MRR 0.885 / 0.885 (`retrieval-eval.log`, AC-6). Only the order of equally scored hits can change. On Windows the old order was the depth-first walk with NTFS's case-insensitive names, so ties between names that differ in case or in `-` versus `/` may now come out the other way, by path. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | `CiWorkflowTest` (T-1) and `IndexOrderTest` (T-4) were written first and failed for the expected reason. Every AC has an automated proof or a recorded command run. |
| P-06 | Simplicity and dependencies | PASS | No new dependency: SnakeYAML was already declared, and the workflow uses only official GitHub actions. The fix is one `sorted(...)`. |
| P-07 | Observability and errors | N/A | No new error path or log. CI uploads the kb-server test reports on failure. |
| P-08 | Documentation follows behaviour | PASS | README (Development, "Continuous integration") and `specs/project.md` ("CI") describe the workflow. docs-check: 0 errors. |

## Independent Review

The spec-reviewer agent checked the change itself. It removed the fix in a scratch copy and saw
`IndexOrderTest` fail with `[c,b,a]`, then traced all breaking edits through `problems()`. Its
verdict: goal met, no blocker. Findings:
1. **[major] verification.md was still the template** when it read it. Fixed: this document. The
   before and after metrics are now also in a saved artifact, `retrieval-eval.log`.
2. **[minor] The Linux snapshot packed working-tree bytes**, which are CRLF for some files because
   of `core.autocrlf`, not the LF content git commits. Fixed: the snapshot stores text with the line
   endings git commits (LF, except `eol=crlf` files) and leaves binaries alone. The Linux run was
   repeated at 14:58:51Z: 37 files normalised, all green, both injected failures red.
3. **[minor] The workflow guard missed `if:` conditions, filtered triggers and a missing
   `distribution: temurin`.** Fixed: `problems()` now reports all three, and the test applies 17
   breaking edits, up from 8. These include the ones the reviewer noted were not exercised
   (kb-explorer job, `push`, `npm test`, working directory).
4. **[minor] The design said the Docker run uses a non-root user; it runs as root.** Fixed in
   design §4 and in the script's comment. The evidence holds, because root also needs an execute bit
   to run a file.
5. **[minor] `relativize` was called O(n log n) times while sorting**, and it logs on every call.
   Fixed: `rebuild()` computes each sort key once. The file list itself is unchanged, duplicates
   included.
6. **[minor] The proposal's "on Windows it does not change at all" overstated it.** Corrected in
   the P-04 row: ties between names that differ in case or punctuation can move on Windows too. The
   golden-set metrics are unchanged.
7. **[minor, outside scope] `DocumentRepository.resolveAlias` also iterates the unsorted
   listing**, so a duplicate alias resolves by file-system order. Listed under Follow-ups.
8. **[minor, speculative] The actions are pinned at `@v4`** (as in `docs.yml`), and GitHub is
   retiring the Node 20 action runtime. Listed under Follow-ups. The reviewer confirmed that the
   upload path, the Gradle cache glob and the npm cache path are correct.

After fixes 2 to 5: `spec verify` (15:03:23Z) PASS, the Linux run PASS, docs-check 0 errors.

## Automated Evidence

`evidence/last-run.json`, ranAt 2026-12-11T15:03:23Z, from the `spec verify` after
`./gradlew cleanTest`, so the tests really ran:
- Policy check: PASS.
- kb-server `gradlew check`: exit 0, 229 tests (226 + CiWorkflowTest 2 + IndexOrderTest 1), 0
  failures, 0 errors.
- kb-explorer `npm test`: exit 0, 76 node:test and 31 Vitest.

Also run:
- `ci-linux-run.sh` → `ci-linux-run.log` (14:58:51Z): RESULT PASS (AC-2, AC-3).
- `retrieval-eval.log`: the golden-set metric lines before and after (AC-6).
- `node tools/docs-check/docs-check.mjs`: 0 errors.

## Follow-ups

- Push the branch, or open a pull request, to get the first real `tests` run. The requester decides
  when.
- Optionally make the `tests` checks required in GitHub branch protection.
- Optionally add `npm run lint` and `tsc -b` for kb-explorer in CI (out of scope here).
- `DocumentRepository.resolveAlias` (`DocumentRepository.java:159`) iterates `findAllDocFiles()`
  unsorted, so two documents claiming the same alias resolve by file-system order. A candidate
  ticket.
- Move the workflows' actions to their current major versions (`@v4` everywhere, including
  `docs.yml`) before GitHub's Node 20 action runtime goes away.

## Verdict

Verdict: GOAL MET
