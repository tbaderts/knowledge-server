# Verification — KS-0006: Add an MIT license to the repository

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | `LICENSE` equals the MIT text with `Copyright (c) 2026 Toni Badertscher` | `repo.test.mjs#the repository passes docs-check` (LICENSE rule: 0 findings on the real file); `docs-check.test.mjs#license text must equal the MIT text` (CRLF and trailing spaces accepted; a changed word, holder or extra line rejected with the line number). See docs-check-run.log | PASS |
| AC-2 | `license` is `MIT` in `kb-explorer/package.json` and `tools/docs-check/package.json` | `repo.test.mjs#package.json files declare MIT` (docs-check-run.log); `package-lock.json` → `packages[""]` also `MIT` | PASS |
| AC-3 | README `## License` links `LICENSE`; the check exits 0 | `repo.test.mjs#the repository passes docs-check`; `docs-check.test.mjs#license section must link LICENSE`; `node tools/docs-check/docs-check.mjs` → 0 error(s), exit 0 (docs-check-run.log) | PASS |
| AC-4 | Missing `LICENSE`, changed text or missing section → exit 1 naming file and rule | `docs-check.test.mjs#missing or changed LICENSE fails the CLI` (`ERROR LICENSE [LICENSE]: LICENSE does not exist`, `… differs from the MIT text at line N`, `ERROR README.md [SECTIONS]: missing section "## License"`, each exit 1); `#license section must link LICENSE`; `#a license spdx other than MIT is a configuration error` (exit 2) | PASS |

## Goal Assessment

The Goal asks for licensing information in oms, knowledge-server and developer-cockpit, with a very
permissive licence such as MIT. For knowledge-server it is met:
- an MIT `LICENSE` at the root, from which GitHub shows the licence;
- a README section;
- the `license` field in the two npm packages;
- a CI-enforced check that the licence stays in place and unchanged.

Holder and year match the developer-cockpit ticket DC-0005. oms (SPEC-0122) and developer-cockpit
(DC-0005) are covered by their own tickets, as the approved proposal states. The Goal as a whole is
met only when those are done.

## Policy Review

<!-- For each policy: PASS, N/A (with reason) or EXCEPTION (only if the design declared it).
     Answer the policy's review questions against the actual diff
     (`git diff $(git merge-base main HEAD)`), not against the design. -->

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | The licence names the copyright holder, not a knowledge repository. `RepositoryNeutralityTest` passed with `--rerun-tasks` (2026-12-11T11:53:16Z, 1 test, 0 failures). |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path-taking entry point changed. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | No tool, resource or REST change in the diff. |
| P-04 | Retrieval changes are measured | N/A | Retrieval untouched. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | The licence tests (T-1, 4 failures) and the repository tests (T-3, 2 failures) were written first and failed before the rule and the files existed. |
| P-06 | Simplicity and dependencies | PASS | No new dependency. The MIT template is a constant in the script, and nothing uses the network. |
| P-07 | Observability and errors | N/A | No kb-server production code changed; the policy check passes. |
| P-08 | Documentation follows behaviour | PASS | Root README License section. `tools/docs-check/README.md` documents the `LICENSE` rule and `sectionLinks`. |

## Independent Review

The spec-reviewer returned **MET**, with no blocking or major findings. It re-ran the check and the
tests. It also compared `LICENSE` byte for byte: ASCII, no BOM, LF line endings, the canonical
choosealicense/SPDX MIT text, and identical to developer-cockpit's `LICENSE`. It confirmed that the
`package-lock.json` edit is the single field npm would write. Findings and their resolution:

1. [minor] verification.md was still the template. **Fixed:** this document.
2. [minor] Nothing pinned the copyright line in the config, so removing the `license` key would
   have silently turned the rule off. **Fixed:** `repo.test.mjs#the licence rule stays configured`
   asserts the `license` block, `sectionLinks` and the `License` section.
3. [minor] The fixture config had been reformatted. **Fixed:** restored from HEAD, with only the new
   keys added (3 lines changed).
4. [minor] The template comment and the design cited OSI as the source of the text, but the text
   is the choosealicense/SPDX form that GitHub detects. **Fixed:** both corrected.
5. [minor] A `sectionLinks` entry missing from `sections` reported nothing when the section was
   absent. **Fixed:** it now reports `SECTIONS`. Covered by
   `docs-check.test.mjs#a sectionLinks entry not listed in sections still requires the section`.
6. [minor] `docs-check-run.log` is in the ticket folder, not in `evidence/`. **Not changed:** agents
   may not write to `evidence/` (hook), and `spec verify` does not run the docs check. KS-0010 is the
   follow-up that makes it part of `spec verify`.

Goal gap noted by the reviewer: oms has no licence yet (SPEC-0122 is at proposal). It is out of
scope here, as the approved proposal states, and listed under Follow-ups.

## Automated Evidence

`spec verify` at the end of implementation: result **pass**, policy check PASS (changes since
main, merge-base cf829168). kb-explorer `npm test`: exit 0 (evidence/kb-explorer-1.log).

The docs check is not a spec module, so its run is recorded in `docs-check-run.log`, made after the
last change:
- `node tools/docs-check/docs-check.mjs` → 0 error(s), exit 0;
- its tests: 24 pass, 0 fail (re-run after the review fixes, together with `spec verify`).

`RepositoryNeutralityTest --rerun-tasks`: 1 test, 0 failures.

## Follow-ups

- The same licence in oms (SPEC-0122, still at the proposal template) completes the Goal across
  the three repositories.

## Verdict

Verdict: GOAL MET
