# Verification — KS-0015: Serve only documents inside the repository

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

All tests named here ran and passed in the latest `spec verify`. The tests for AC-1 to AC-4, AC-6
and AC-8 failed before the change.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | MCP: other files are "Document not found" | `RepositoryConfinementTest#toolsReadDocumentsOnly` (evidence/kb-server-1.log) | PASS |
| AC-2 | REST: a refused file is answered like a missing one | `RepositoryConfinementTest#restAnswersARefusedFileLikeAMissingOne` (evidence/kb-server-1.log) | PASS |
| AC-3 | A file link leading outside is not listed, searchable, a resource or readable | `RepositoryConfinementTest#aLinkLeadingOutsideIsNotADocument`, `#aListedResourceReplacedByALinkLeadingOutsideIsRefused` (evidence/kb-server-1.log) | PASS |
| AC-4 | A folder link leading outside is not followed | `RepositoryConfinementTest#aFolderLinkLeadingOutsideIsNotFollowed` (evidence/kb-server-1.log) | PASS |
| AC-5 | Links inside the repository and a linked repository folder are served | `DocumentRepositoryTest.Confinement#linksInsideTheRepositoryAreServed`, `#aLinkedRepositoryFolderIsServed`, `#aLinkedRepositoryFolderCanBePointedAtANewVersion` (evidence/kb-server-1.log) | PASS |
| AC-6 | `data.json` exists as a link target; missing and outside targets are broken | `ConceptLinksTest#existenceOfOtherFilesAndOfLinksLeadingOutside` (evidence/kb-server-1.log) | PASS |
| AC-7 | Existing behaviour unchanged | `./gradlew check`: 300 tests, 0 failed, 1 skipped (needs a file system that ignores case); no existing test changed (evidence/kb-server-1.log) | PASS |
| AC-8 | The Links panel shows `data.json` as plain text; document links still open | `LinksPanel.test.tsx`, "shows a link to a file that is not a document as plain text" (evidence/kb-explorer-1.log) | PASS |

## Goal Assessment

The server no longer hands out files that are not documents, and no symbolic link leads outside. The
independent reviewer tried odd paths, link chains, overlapping repositories and re-pointed roots,
and found no leak.

Two statements in the approved documents were wrong:

- **The proposal said nothing changes in kb-explorer.** Its Links panel made every existing link
  clickable, so a link to `data.json` ended in a "Could not load" error. On the requester's decision
  of 2026-12-24 the panel is fixed in this ticket (AC-8).
- **The design says a linked repository folder was already served.** It could be read by path, but
  nothing in it was listed or indexed. Such repositories are now listed and searchable.

Left out on purpose: secrets written inside Markdown documents, and hard links.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Test data is neutral; `RepositoryNeutralityTest` passes. |
| P-02 | Knowledge repositories are read-only and confined | PASS | Real paths are checked on every read and listing; tested over MCP, REST and resources. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | Names, parameters and fields unchanged; the narrower reading is the approved **BREAKING** change. |
| P-04 | Retrieval changes are measured | PASS | recall@5 1.000 and MRR 0.885 before the change; 1.000 and 0.885 after it. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Tests written first and seen to fail; see tasks.md for T-6, which guards existing behaviour. |
| P-06 | Simplicity and dependencies | PASS | One server class with one new public method, one shared rule in kb-explorer, no dependency. |
| P-07 | Observability and errors | PASS | The existing "Document not found" error; each ignored linked file is logged at DEBUG. |
| P-08 | Documentation follows behaviour | PASS | The READMEs of kb-server and kb-explorer describe what is served and how links are treated. |

## Independent Review

The spec-reviewer agent reviewed the ticket twice. Verdict both times: MET, no blocking finding. The
second round covered all changes made after the first one (T-6 and T-7).

| Finding | Severity | Resolution |
|---|---|---|
| kb-explorer's Links panel opens files that are no longer served | major | fixed (AC-8, T-7); confirmed in the second round |
| The README promised a DEBUG line for every ignored file; `notes.md` → `.env` had none | minor | fixed: logged, and the README is exact |
| The README overstated folder links | minor | fixed: documents behind them can be read by path but are not listed |
| No test for a re-pointed repository folder, or a listed resource replaced by an outside link | minor | fixed: both added |
| Only `.env` was tried over REST without the prefix | minor | fixed: all three files |
| Overlapping repositories: a document that links from the inner to the outer one is listed but not indexed | minor | accepted: unusual setup, nothing leaks |
| `/documents/links` for a file that is not a document needs the repository prefix | minor | accepted: citations use full paths |
| Second round: a document name that links to another kind of file (`notes.md` → `.env`) counts as an existing link target but cannot be read, so its link in kb-explorer ends in an error | minor | accepted: rare setup, nothing leaks |

## Automated Evidence

`evidence/last-run.json`: PASS. Policy check: no errors or warnings.

| Module | Command | Exit code |
|---|---|---|
| kb-server | `./gradlew check` | 0 |
| kb-explorer | `npm test` (87 node tests, 47 component tests) | 0 |
| docs-check | `node docs-check.mjs --root ../..` | 0 |
| docs-check | `npm test` | 0 |

The kb-server result was reused in the last run, because its code had not changed since it passed.
`npm run lint` and `npx tsc -b` in kb-explorer are clean too. The UI was not opened in a browser.

## Follow-ups

- HTTP status of a missing document (500 today, review finding M4).
- Note for consumers: JSON and YAML files can no longer be read through the server. Put the content
  in Markdown, or read the file directly.

## Verdict

Verdict: GOAL MET
