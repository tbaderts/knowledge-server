# Verification — KS-0003: Show document relations in kb-explorer

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

Server tests: `kb-server/src/test/java/io/kbserver/api/KnowledgeApiControllerTest.java` (run by
`./gradlew check`, log `evidence/kb-server-1.log`). Explorer tests under `kb-explorer/src/` (run
by `npm test`, log `evidence/kb-explorer-1.log`).

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Outgoing relations of A: resolved target with path and title, unresolved with its text | `KnowledgeApiControllerTest#relationsEndpointListsDeclaredRelations` (also: a related document without a title has a null title) | PASS |
| AC-2 | Incoming relation at B with A's path and title; outgoing empty | `KnowledgeApiControllerTest#relationsEndpointListsIncomingRelations` | PASS |
| AC-3 | Names as declared; empty list without names | `KnowledgeApiControllerTest#relationsEndpointReturnsNames` | PASS |
| AC-4 | Unknown and outside paths: 200 with three empty lists | `KnowledgeApiControllerTest#relationsEndpointIsEmptyForUnknownPaths` (four paths, two of them with `..`) | PASS |
| AC-5 | "Relations" block: each relation name once, targets by title, count in the heading | `components/RelationsPanel.test.tsx` "groups outgoing relations by name"; `okf/relations.test.ts`; `services/api.test.ts` "getRelations asks the relations endpoint for the document" | PASS |
| AC-6 | Clicking a related document opens it | `App.test.tsx` "the relations panel opens a related document" (body shown, `?doc=` names it) | PASS |
| AC-7 | Unresolved target is text, not a button; "Related from" lists source and relation name | `RelationsPanel.test.tsx` "shows unresolved targets as text and lists incoming relations" | PASS |
| AC-8 | "Also known as" with the names; nothing extra without names and relations; links unchanged | `App.test.tsx` "the header shows the other names of a document", "a document without an OKF type still shows its other names" and "a document without names and relations looks as before"; `RelationsPanel.test.tsx` "renders nothing without relations"; the existing links test passes unchanged | PASS |
| AC-9 | Failed relations request: document, contents and links still shown, no relations block | `App.test.tsx` "a failed relations request leaves the document, contents and links in place"; `RelationsPanel.test.tsx` "renders nothing when the request fails" | PASS |

## Goal Assessment

The Goal: "show the typed relations of a document (and its names) in kb-explorer, with the REST
endpoint that needs."

- **Met:** the explorer shows, for the open document, the relations it declares (grouped by
  relation name), the relations declared to it, and its other names in the header. They come from
  the new `GET /api/kb/documents/relations`.
- **Not checked in a browser.** The evidence is component tests in jsdom and the controller test;
  nobody has looked at the panel in the running app in this ticket. Layout and wording are
  therefore unreviewed by eye.
- **Left out on purpose** (approved in the proposal): graph view, more than one step, scoped
  search in the explorer, editing.

## Policy Review

Reviewed against `git diff` from `4a11369`, KS-0003 files only (the tree also holds the KS-0002
change).

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No names in code; tests use invented documents; `RepositoryNeutralityTest` passes. |
| P-02 | Knowledge repositories are read-only and confined | PASS | The endpoint returns data from the in-memory relation graph only. The path is canonicalised through `DocumentRepository`, which checks that it lies inside a repository root before it looks at the file system; no content is read. Paths with `..` return empty lists (test). |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | One new endpoint; no existing response, parameter or tool changed. |
| P-04 | Retrieval changes are measured | PASS | Not applicable: no search, ranking, chunking or indexing code is touched by this ticket; `RetrievalEvalTest` still passes. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Each AC maps to a test above. The tests were written and seen failing before the code (server: compile failure; explorer: failing node tests). The review fixes came with their tests; the one-request test was checked to fail without the fix. |
| P-06 | Simplicity and dependencies | PASS | One endpoint, three records, one component, one pure module; no dependency. |
| P-07 | Observability and errors | PASS | `log.info` like the sibling endpoints; `spec check` passes. A request without `path` gets Spring's default 400, as on the existing links endpoint (not Problem+JSON; see Follow-ups). |
| P-08 | Documentation follows behaviour | PASS | `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md` (REST table) and `kb-explorer/README.md`. |

## Independent Review

The spec-reviewer agent reviewed the KS-0003 change with fresh context. Its verdict: goal met,
eight ACs proven and AC-8 "weak", all policies pass, two major and five minor findings. The ticket
was reopened to implement for them (T-7).

| # | Severity | Finding | Resolution |
|---|---|---|---|
| 1 | major | The header mounts after the panel, so react-query could request the relations twice per document; no test asserted one request | Fixed: one query definition (`src/services/queries.ts`) with a 60 s `staleTime`; `App.test.tsx` "one relations request per document, although the header mounts after the panel". The test fails when the `staleTime` is removed (checked) |
| 2 | major | Names were not shown for a document without an OKF type, which has no header block (AC-8 weak) | Fixed: "Also known as" is rendered on its own for such a document; `App.test.tsx` "a document without an OKF type still shows its other names" |
| 3 | minor | Relation groups had an `aria-label` repeating the visible name | Fixed: `aria-labelledby` on the visible name; test asserts the accessible name |
| 4 | minor | A long relation name in "Related from" could squeeze the document button away | Fixed: the relation name truncates at 45 % of the row, with the full name as tooltip. Not checked in a browser |
| 5 | minor | No server test for a related document without a title | Fixed: `relationsEndpointListsDeclaredRelations` asserts a null title for it |
| 6 | minor | Dead null check on `names` in the controller | Fixed: removed |
| 7 | minor | The design said the path is "only a map key"; it is first canonicalised through the confined `DocumentRepository` | Fixed: wording corrected in design.md and in the policy table above |

The reviewer also noted that a request without `path` gets Spring's default 400 rather than
Problem+JSON. That is the behaviour of the existing sibling endpoints and is listed as a follow-up.

`spec verify` was run again after these changes (see below).

## Automated Evidence

`evidence/last-run.json`, run at 2026-12-03T11:56:28.456Z, after the last code change: result pass; policy check (changes since main (merge-base 4a11369e))
with 0 errors and 0 warnings.

| Module | Command | Exit | Log | Tests |
|---|---|---|---|---|
| kb-server | `./gradlew check` | 0 | `evidence/kb-server-1.log` | 207 tests, 0 failures (clean run) |
| kb-explorer | `npm test` | 0 | `evidence/kb-explorer-1.log` | node: 76 tests, 0 failures; vitest: 31 of 31 passed |

Also run by hand, not part of the evidence: `npx tsc -b` and `npm run lint` in kb-explorer, both
without findings.

## Follow-ups

- **Look at it in the browser** with the sample repository, and adjust wording or layout if needed.
- **Scoped search in the explorer** (`relatedTo` on the REST search endpoints).
- **A graph view**, if lists turn out not to be enough.
- **Problem+JSON for a missing `path` parameter** on the document endpoints (links, sections, read,
  relations), which today answer with Spring's default 400.

## Verdict

Verdict: GOAL MET
