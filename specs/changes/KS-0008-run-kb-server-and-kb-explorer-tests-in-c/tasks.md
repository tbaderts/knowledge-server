# Tasks — KS-0008: Run kb-server and kb-explorer tests in CI

> **Stage 3 of 3 — the executable plan.** The implement stage works top to bottom and ticks each
> box only when its `verify:` check passes. Keep tasks small (one focused change, about one
> red→green cycle) and in dependency order:
>
> 1. Contracts (oms-contracts) and regeneration
> 2. Migration (new Liquibase changelog)
> 3. Behaviour, one task per AC or slice: write the failing test, implement, make it green
> 4. Wiring: API, messaging, configuration
> 5. Observability (logs, metrics)
> 6. Knowledge base and docs
> 7. Full verification (`spec verify`)
>
> Format, which the gate parses:
>
> ```
> - [ ] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.example.oms…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Write CiWorkflowTest (problems checker, real-file test, breaking-edit test); see it fail because the workflow does not exist (AC-1)
  - files: kb-server/src/test/java/io/kbserver/CiWorkflowTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.CiWorkflowTest'` fails only on the missing `.github/workflows/tests.yml`
- [x] **T-2** Add the tests workflow (AC-1)
  - files: .github/workflows/tests.yml
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.CiWorkflowTest'` passes (2 tests)
- [x] **T-3** Make kb-server/gradlew executable in git (AC-4)
  - files: kb-server/gradlew
  - verify: `git ls-files -s kb-server/gradlew` shows mode 100755
- [x] **T-4** Write IndexOrderTest (forward vs reversed listing, tied documents); see it fail (AC-5)
  - files: kb-server/src/test/java/io/kbserver/index/IndexOrderTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.IndexOrderTest'` fails because the reversed listing reverses the tied hits
- [x] **T-5** Sort indexed files by repository-qualified path in KnowledgeIndexService.rebuild() (AC-5)
  - files: kb-server/src/main/java/io/kbserver/index/KnowledgeIndexService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.*' --tests 'io.kbserver.kb.*'` passes, IndexOrderTest included
- [x] **T-6** Measure retrieval after the fix (AC-6)
  - files: (none)
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.index.RetrievalEvalTest' --rerun-tasks` passes; recall@5 and MRR noted in tasks Notes next to the baseline 1.000 / 0.885
- [x] **T-7** Run the Linux Docker run script: both jobs green on a clean copy, both red with an injected failing test (AC-2, AC-3)
  - files: specs/changes/KS-0008-run-kb-server-and-kb-explorer-tests-in-c/ci-linux-run.sh, specs/changes/KS-0008-run-kb-server-and-kb-explorer-tests-in-c/ci-linux-run.log
  - verify: `bash specs/changes/KS-0008-run-kb-server-and-kb-explorer-tests-in-c/ci-linux-run.sh` exits 0, and its log shows kb-server exit 0 with ≥ 225 tests and 0 failures, kb-explorer exit 0 with 76 + 31, and both must-fail runs non-zero
- [x] **T-8** Document the workflow in README.md (Development) and specs/project.md (Tests) (AC-1)
  - files: README.md, specs/project.md
  - verify: `node tools/docs-check/docs-check.mjs` reports 0 errors
- [x] **T-9** Run spec verify (AC-1)
  - files: (none)
  - verify: `node specs/tools/spec.mjs verify KS-0008` exits 0

## Notes

- T-3 stages the mode change of `kb-server/gradlew` in the git index (`git update-index --chmod=+x`). Nothing is committed.
- Amendment (proposal re-approved 2026-12-11 14:42): the first Linux run failed `KnowledgeBaseToolsTest$Unchanged#searchWithoutRelatedToIsUnchanged` because the index followed file-system order. T-4 to T-6 were added for the fix. The Docker run became T-7, docs T-8 (done before the amendment), verify T-9. The script `ci-linux-run.sh` was written before the amendment, and its path handling was fixed after the first attempt wrote no snapshot.
- T-6: RetrievalEvalTest after the fix: 13 queries, recall@5 1.000, MRR 0.885, the same as the baseline (1.000 / 0.885).
