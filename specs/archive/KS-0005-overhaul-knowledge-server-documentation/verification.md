# Verification — KS-0005: Overhaul knowledge-server documentation

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Root README: 7 sections, links both components, ≥ 2 SVG, check exits 0 | `repo.test.mjs#the repository passes docs-check` (0 findings); `docs-check.test.mjs#missing root section is reported`, `#component not linked is reported`, `#too few SVGs is reported`; `node tools/docs-check/docs-check.mjs` → `docs-check: 0 error(s)`, exit 0 (docs-check-run.log) | PASS |
| AC-2 | kb-server and kb-explorer READMEs: 5 sections, ≥ 1 SVG | `repo.test.mjs#the repository passes docs-check`; `docs-check.test.mjs#missing component README or section is reported` | PASS |
| AC-3 | Every embedded SVG valid, safe, legible in light and dark | `docs-check.test.mjs#svg rules` (script, foreignObject, image, on…=, external href, viewBox, malformed, root, background; dark styles accepted) and `#svg with script is reported`; the 5 real SVGs pass `SVG-RULES` in the repository test; previews in `renders/*.png` | PASS |
| AC-4 | Relative links in READMEs, `specs/project.md`, `examples/**/*.md` resolve | `repo.test.mjs` (LINKS over `linkChecked`); `docs-check.test.mjs#broken links are reported with file and rule`, `#links inside code are not checked` | PASS |
| AC-5 | Broken link, SVG with `<script>`, missing section → non-zero exit naming file and rule | `docs-check.test.mjs#broken links are reported with file and rule` (CLI: `ERROR README.md [LINKS]: broken link: gone.md`, exit 1), `#svg with script is reported` (CLI exit 1, `[SVG-RULES]: contains <script>`), `#missing section is reported` (CLI exit 1, `[SECTIONS]`), `#exit code is 1 on findings and 0 when clean` (also exit 2 on usage errors) | PASS |
| AC-6 | `kb-server/docs/ARCHITECTURE.md` gone; no live doc names it | `repo.test.mjs#ARCHITECTURE.md is gone`; `ARCHITECTURE.md` is a retired term, so `repo.test.mjs#the repository passes docs-check` proves no live doc contains it | PASS |
| AC-7 | No retired term (`oms-mcp-server`, `oms-kb-explorer`, `searchOrders`, `monorepo`, `migrated from`) in live files | `repo.test.mjs#the repository passes docs-check` (RETIRED over READMEs, `specs/project.md`, `.env.example`, `docker-compose.yml`, `scripts/**`, `examples/**/*.md`); `docs-check.test.mjs#retired terms are reported` | PASS |
| AC-8 | README tool set = `@Tool` names; ports equal `application.yml` and `docker-compose.yml` | `repo.test.mjs#the repository passes docs-check` (TOOLS: five tools incl. `ping`; PORT: 8091 vs `server.port`, 8091 vs `SERVER_PORT:-8091`, 8097 vs `UI_PORT:-8097`); `docs-check.test.mjs#tool list must match @Tool names`, `#port must match source` | PASS |
| AC-9 | `RepositoryNeutralityTest` passes without the "migrated from" exemption | `io.kbserver.RepositoryNeutralityTest#noOmsReferencesInRepository`: `kb-server/build/test-results/test/TEST-io.kbserver.RepositoryNeutralityTest.xml` tests=1 failures=0 errors=0, run 2026-12-11T11:41:02Z after `./gradlew cleanTest`, so after the last documentation change; `./gradlew check` exit 0 (evidence/kb-server-1.log, 225 kb-server tests, 0 failures). The reviewer also passed it with `--rerun-tasks` | PASS |
| AC-10 | CI runs the check and its test on push and pull request; a violation fails the job | `repo.test.mjs#CI workflow runs docs-check` (`.github/workflows/docs.yml`: `on: push, pull_request`; steps `node tools/docs-check/docs-check.mjs` and `npm --prefix tools/docs-check test`; no `continue-on-error`); non-zero exit on a violation proven by the AC-5 tests. Not yet observed on GitHub: the change is not pushed. | PASS |

## Goal Assessment

The Goal asked for six things; each is delivered:

- **Professional root README with SVG architecture and request flow:** rewritten with seven
  sections; `.github/readme/architecture.svg` and `request-flow.svg` embedded. Visual quality is a
  judgement for the requester: previews in `renders/`.
- **kb-server and kb-explorer READMEs** with purpose, architecture, core features, run and
  configuration, each with an SVG (kb-server has two: packages and retrieval pipeline).
- **ARCHITECTURE.md folded and deleted:** all nine sections were mapped into `kb-server/README.md`
  (Purpose ← §1 and §9; Architecture ← §2, §3, §4, §5, §6 limits, §8; Core features ← the tools
  table, relations, resources and prompts, the REST table; Configuration ← §6; Testing ← §7). The
  Mermaid and ASCII diagrams became SVG. The file is deleted.
- **Outdated information removed:** the migration note, the `searchOrders` smoke-test check and its
  neutrality-test exemption are gone. Statements were re-checked against the code; the READMEs now
  list the `ping` tool, which they had omitted, and the smoke test checks all five tools.
- **Structure checked in CI:** `tools/docs-check` plus `.github/workflows/docs.yml`.

Left out on purpose (proposal scope): running the Gradle and npm suites in CI, and the spec-workflow
files installed from the other repository. AC-10 is proven by the workflow file and the check's exit
codes, not by a GitHub run, because nothing has been pushed yet.

## Policy Review

<!-- For each policy: PASS, N/A (with reason) or EXCEPTION (only if the design declared it).
     Answer the policy's review questions against the actual diff
     (`git diff $(git merge-base main HEAD)`), not against the design. -->

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No live file names the former project: `RepositoryNeutralityTest` passes without the "migrated from" exemption; its one new exemption is `tools/docs-check/docs-check.config.json`, an exact path whose content is the list of forbidden names. Diagrams and examples use the sample repository. |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path-taking entry point changed; the READMEs keep stating that repositories are mounted read-only and that request paths are confined. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | No tool, parameter, `kb://` URI or REST change in the diff; documentation only, plus a test and the smoke script. |
| P-04 | Retrieval changes are measured | N/A | Indexing, chunking and ranking untouched. `RetrievalEvalTest` still passes (3 tests, 0 failures). |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | The docs-check rule tests (T-1) and the repository test (T-3) were written first and failed (module missing; 26 findings on the old docs) before the script and the READMEs; every AC maps to a passing test above. |
| P-06 | Simplicity and dependencies | PASS | No new library: docs-check uses Node built-ins only (design decision, js-yaml rejected). One GitHub Actions workflow with `actions/checkout` and `actions/setup-node`, recorded in the design. |
| P-07 | Observability and errors | N/A | No production code changed (rule R01 passes in the policy check). |
| P-08 | Documentation follows behaviour | PASS | This ticket is the documentation; TOOLS and PORT now tie the READMEs to the code. Consumer note in Follow-ups (links to the deleted ARCHITECTURE.md from other repositories). |

## Independent Review

The spec-reviewer returned **MET**, with no blocking findings. It re-ran the docs check, its tests,
`RepositoryNeutralityTest --rerun-tasks` and `xmllint` on all five SVGs. It also ran a case-exact
link check (CI runs on Linux) and verified the README facts against the code. Findings and their
resolution:

1. [major] The evidence contained no docs-check run. **Fixed:** the run is recorded in
   `docs-check-run.log` and cited above. Making docs-check a `spec verify` command would need a
   change to `specs/config.json`, which agents may not edit. It is listed under Follow-ups.
2. [major] The Gradle run behind AC-9 was `UP-TO-DATE`, so the test did not actually run. **Fixed:**
   `./gradlew cleanTest` before `spec verify`. The test re-ran at 11:41:02Z and passed.
3. [minor] The `io.kbserver.tools` label in `kb-server-architecture.svg` overflowed its box,
   because CSS overrode the font-size attribute. **Fixed:** an inline `style` instead. Re-rendered
   in `renders/`.
4. [minor] The README did not say that `searchKnowledgeBase` lists the known repositories when it
   gets an unknown one. **Fixed:** a sentence in the tools table.
5. [minor] The `[<breadcrumb> (cont.)]` prefix of continuation chunks was missing. **Fixed:**
   restored.
6. [minor] Three smaller details from ARCHITECTURE §3 were dropped, and the root README no longer
   said where the golden-set format is described. **Fixed:**
   - a related document is listed once per relation name;
   - each direction is walked on its own for `relatedTo`;
   - `validate-against-spec` also confirms what complies (checked against `KbMcpFeaturesConfig`
     step 4);
   - the golden-set pointer is back in the root README.
7. [minor] The kb-explorer library list was dropped. **Fixed:** added to the Stack row.
8. [minor] `liveDocs` did not cover the SVGs. **Fixed:** `.github/readme/*.svg` and
   `*/docs/images/*.svg` added. The check is still clean.

**Goal gap the reviewer named.** Test fixtures in both modules still use trading-flavoured examples,
which predate this ticket:
- kb-explorer: `App.test.tsx`, `okf/fixtures.ts`, `DocumentViewer.test.tsx`;
- kb-server: `DocumentRepositoryTest`, `FrontMatterTest`, `OkfMetadataTest`, `SectionChunkerTest`.

`cockpit.yaml` also cites an id from the other repository. These are test code and configuration,
which the approved proposal puts out of scope ("Code … changes"), and `RepositoryNeutralityTest`
passes on them. They are not documentation, so they are recorded as a follow-up rather than
treated as a material gap. The docs-check header comment that mentioned the split was reworded.

## Automated Evidence

`spec verify` at 2026-12-11T11:41:31Z (after `./gradlew cleanTest`, so the kb-server tests really
ran rather than being up to date): result **pass**, policy check PASS (no errors or warnings, scope:
changes since main, merge-base 2600e8d1).

| Module | Command | Exit | Log |
|---|---|---|---|
| kb-server | `./gradlew check` | 0 (225 tests, 0 failures) | evidence/kb-server-1.log |
| kb-explorer | `npm test` | 0 (76 `node:test` + 31 Vitest tests) | evidence/kb-explorer-1.log |

The docs check is not a spec module, so `spec verify` does not run it. Its run is recorded in the
ticket folder, `docs-check-run.log`, made after the last documentation change:
`node tools/docs-check/docs-check.mjs` → `docs-check: 0 error(s)`, exit 0, and the 17 tests of
`tools/docs-check/test/` → 17 pass, 0 fail.

## Follow-ups

- Move the trading-flavoured test fixtures (listed under Independent Review) to the lending-library
  sample, and drop the foreign ticket id from `cockpit.yaml`. P-01 asks tests to use the sample
  repository.
- Make the docs check part of `spec verify`, as a module or verify command in `specs/config.json`.
  Only a human may change that file.
- Add CI jobs for `./gradlew check` and kb-explorer `npm test` (only the docs check runs in CI today).
- Consumer note: other repositories that link `kb-server/docs/ARCHITECTURE.md` (for example a page
  describing how they use the server) should link `kb-server/README.md#architecture` instead.
- `mcp.transport` in `application.yml` and the `MCP_TRANSPORT` switch in `run-server.sh` are not
  read by any code; the transport follows the profile. Remove or wire them in a code ticket.

## Verdict

Verdict: GOAL MET
