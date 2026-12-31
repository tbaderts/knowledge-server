# Verification — KS-0023: Give Knowledge Server its own logo and banner

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output.

## Acceptance Criteria Results

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | The README opens with the banner | `brand.test.mjs` "the README opens with the banner", `repo.test.mjs` "the repository passes docs-check" (evidence/docs-check-2.log); docs-check 0 errors (evidence/docs-check-1.log) | PASS |
| AC-2 | The name is the same outlines in four files | `brand.test.mjs` "the name is the same outlines everywhere" (evidence/docs-check-2.log) | PASS |
| AC-3 | Titled and self-contained | `brand.test.mjs` "every logo file is titled and self-contained", favicon included (evidence/docs-check-2.log) | PASS |
| AC-4 | Link preview 1280 × 640 | `brand.test.mjs` "the link preview is 1280 × 640" (evidence/docs-check-2.log) | PASS |
| AC-5 | The header shows the mark, in token colours, and leads home | `App.test.tsx` "the header shows the mark", "the logo links home…"; `contrast.test.ts` "the mark meets 3:1 on the header"; `styleRules.test.ts` (evidence/kb-explorer-1.log); `brand.test.mjs` "the mark is the same drawing everywhere" | PASS |
| AC-6 | The tab shows the mark; no `vite.svg` | `favicon.test.ts` "the tab shows the mark" (evidence/kb-explorer-1.log). A real `vite build` into a temporary folder held `favicon.svg`, linked by its `index.html`, and no `vite.svg` | PASS |
| AC-7 | No name of a particular repository | `RepositoryNeutralityTest#noOmsReferencesInRepository`, executed 2026-12-31T09:23:33Z, 0 failures (evidence/kb-server-1.log, reused: kb-server has not changed) | PASS |

## Goal Assessment

The goal asks for better looking pages with a logo and designs that do not depend on OMS. For this repository that is
met: the README opens with a banner, the logo exists for light and dark backgrounds, and the web UI and its tab show the same mark. Lettering, colour
and drawing are the project's own. The header was looked at once in a real build.

One part of the GitHub page stays as it is until the maintainer acts: the link preview is a repository setting and needs an upload. The approved
proposal leaves it out. The developer-cockpit half of the goal is DC-0021.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path handling changes |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | None changes |
| P-04 | Retrieval changes are measured | N/A | No retrieval change |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | |
| P-06 | Simplicity and dependencies | PASS | |
| P-07 | Observability and errors | N/A | Static images |
| P-08 | Documentation follows behaviour | PASS | |

## Reviews

| Review | Ran | Findings |
|---|---|---|
| code-review | yes | 1 |
| security-review | n/a: no security-relevant path is changed | 0 |
| acceptance-review | yes | 2 |

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | The banner counts as an SVG of the README, so docs-check would no longer notice a deleted diagram | fixed | `root.minSvg` is 3; test "the banner does not stand in for a diagram" failed before |
| F-2 | acceptance-review | Gradle may treat the name scan of AC-7 as up to date, since the scanned files are not inputs of the test task | rejected | True, but older than this ticket and without effect here: the scan ran in the verify run (timestamp above), after the last change to a scanned file. See Follow-ups |
| F-3 | acceptance-review | The `minSvg` change was not in the design | fixed | Recorded in design.md, Alternatives & Decisions, and in tasks.md, Notes |

## Automated Evidence

`evidence/last-run.json`, 2026-12-31T09:46:04Z: pass. Policy check without errors; kb-explorer `npm test` exit 0; docs-check `node docs-check.mjs`
and `npm test` exit 0; kb-server `./gradlew check` exit 0 (reused from the run before, unchanged since).

The run before that failed on one existing test, `ChatPanel.test.tsx` "asks, streams Markdown and opens a source": 5.4 s against a limit of 5 s, with
a build and another project's integration tests on the same machine. Nothing was changed for it. On a quieter machine the suite passed, in 20 s
instead of 92 s.

## Follow-ups

- Upload the link preview in the repository's settings (maintainer): `drafts/knowledge-server-link-preview.png`.
- Declare the files that `RepositoryNeutralityTest` scans as inputs of the Gradle test task, so that a cached run cannot hide a new name.
- `ChatPanel.test.tsx` can time out on a loaded machine.

## Verdict

Verdict: GOAL MET
