# Design — KS-0003: Show document relations in kb-explorer

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- **Server.** `kb-server/src/main/java/io/kbserver/docs/ConceptRelations.java` (KS-0001) holds the
  relation graph in memory: `entity(path)` (with `names` and `title`), `outgoing(path)` (declared
  order; `target` is null and `targetText` kept when nothing matched) and `incoming(path)` (sorted
  by relation name, then source). All three answer with empty results for an unknown path. The
  path is canonicalised through `DocumentRepository`, which refuses anything outside a repository
  root, and is then a lookup key; no file content is read.
- **REST.** `kb-server/src/main/java/io/kbserver/api/KnowledgeApiController.java` serves
  kb-explorer. The closest example is `GET /api/kb/documents/links`: it takes `path`, asks
  `ConceptLinks` and returns a record (`LinksResponse`), with empty lists for unknown paths. Its
  test is `KnowledgeApiControllerTest#linksEndpointListsOutgoingAndBacklinks` (WebTestClient bound
  to the controller, documents in a temp folder).
- **Explorer.** `kb-explorer/src/components/LinksPanel.tsx` loads the links with react-query
  (`kbApi.getLinks` in `src/services/api.ts`, type `DocLinks` in `src/types/index.ts`) and renders
  two lists in the right-hand aside of `App.tsx`, below `TableOfContents`.
  `src/components/DocumentHeader.tsx` renders the metadata block from `okf/header.ts`. Component
  tests run in vitest with `kbApi` mocked (`src/App.test.tsx`); `src/services/api.test.ts` checks
  the URLs with node's test runner.

## Approach

1. **Endpoint** in `KnowledgeApiController`: `GET /documents/relations?path=`. The controller gets
   `ConceptRelations` as a fourth constructor argument (it is a Spring bean already) and maps
   - `names` from `entity(path)` (empty list when there is no entity or no names),
   - `outgoing` from `outgoing(path)`: relation name, target path, target title (from
     `entity(target)`), `targetText`,
   - `incoming` from `incoming(path)`: relation name, source path, source title.
   It logs like the other endpoints (`[API] GET …`).
2. **API client and type:** `kbApi.getRelations(path)` and `DocRelations` in the explorer, written
   like `getLinks` / `DocLinks`.
3. **`RelationsPanel.tsx`**, a sibling of `LinksPanel`, placed between `TableOfContents` and
   `LinksPanel` in `App.tsx`. It renders nothing while loading, on error, or when both lists are
   empty.
   - "Relations (n)": outgoing entries grouped by relation name in order of first appearance
     (pure function `groupByRelation` in `src/okf/relations.ts`). The relation name is a small
     sub-heading; under it the targets as buttons labelled with the title (fallback: file name).
     An unresolved target is a struck-through `<span>` with its `targetText`.
   - "Related from (n)": one row per incoming relation: a button with the source title and the
     relation name as muted text next to it.
4. **Header:** `DocumentHeader` runs the same query (same query key `['relations', path]`, so
   react-query makes one request) and renders "Also known as: a, b" under the pills when names
   exist. A failed or pending query renders nothing.

```mermaid
flowchart LR
  RP[RelationsPanel] --> Q["useQuery(['relations', path])"]
  DH[DocumentHeader] --> Q
  Q --> API["GET /api/kb/documents/relations"]
  API --> CR[ConceptRelations]
```

## Contract Changes

One new endpoint, additive. No existing endpoint or MCP tool changes.

```
GET /api/kb/documents/relations?path=<repository>/<path>.md   → 200
{
  "names": ["Fines", "Late fees"],
  "outgoing": [
    { "relation": "depends on", "target": "sample/concepts/loan-lifecycle.md",
      "title": "Loan lifecycle", "targetText": "loan-lifecycle" },
    { "relation": "uses", "target": null, "title": null, "targetText": "no-such-thing" }
  ],
  "incoming": [
    { "relation": "constrains", "source": "sample/guides/renewals.md", "title": "Renewals" }
  ]
}
```

Java records in the controller: `RelationsResponse(List<String> names, List<OutgoingRelation>
outgoing, List<IncomingRelation> incoming)`, `OutgoingRelation(String relation, String target,
String title, String targetText)`, `IncomingRelation(String relation, String source, String
title)`. TypeScript: `DocRelations` with the same fields (`target` and `title` nullable). Unknown
path: 200 with three empty lists.

## Data & Persistence

None — nothing is stored; the graph is the one KS-0001 builds from front matter.

## Events & Messaging

None — no events or messages in this system.

## Domain, State & Orchestration

No state. Errors: an unknown or outside path is not an error (empty response, like links). In the
explorer a failed request leaves the rest of the page as it is.

## Alternatives & Decisions

- **Own endpoint** instead of adding names and relations to `GET /documents` or to the links
  response. Rejected: both would change existing responses and load relation data for every
  document in the list; the approved proposal names the new endpoint.
- **Titles in the response.** The panel could look titles up in the document list as `LinksPanel`
  does. Sending the title is one field and keeps the panel working without that second query.
  The file name is the fallback when a document has no title.
- **Separate panel component** instead of extending `LinksPanel`: links stay untouched (AC-8,
  "links panel is unchanged") and each panel hides itself independently.
- **Two components share one query** instead of lifting the data into `App`/`DocumentViewer`
  props: react-query deduplicates by key, and no props change on existing components.
- **Incoming label:** relation name as declared, no invented inverse (proposal, resolved question).
- **No new dependency**, no build change.
- **Changed after the independent review.** (1) The query is defined once in
  `src/services/queries.ts` with a `staleTime` of 60 s: the header mounts after the panel, and
  without it react-query would fetch the relations a second time. (2) "Also known as" is shown
  also for a document without an OKF type (which has no header block), in a block of its own.
  (3) Relation groups are labelled with `aria-labelledby` on the visible name; long relation names
  truncate. (4) Server test for a related document without a title.

## Risks & Mitigations

- **Existing component tests mock `kbApi` without `getRelations`.** The query would fail and the
  UI shows no relations, which is the designed behaviour (AC-9), but the mocks are extended so the
  tests state it explicitly.
- **The controller constructor changes**: the only callers are Spring and
  `KnowledgeApiControllerTest`.
- **Older server, newer explorer:** 404 on the endpoint → no relations shown (AC-9).

## Test Strategy

| AC | Level (unit / web-mvc / integration / e2e) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | web (WebTestClient) | `kb-server/…/api/KnowledgeApiControllerTest#relationsEndpointListsDeclaredRelations` | outgoing of A: `uses` → B's path and title; `uses` → target null, targetText `no-such-thing` |
| AC-2 | web | `KnowledgeApiControllerTest#relationsEndpointListsIncomingRelations` | incoming of B: `uses`, A's path and title; outgoing empty |
| AC-3 | web | `KnowledgeApiControllerTest#relationsEndpointReturnsNames` | names as declared; empty list for a document without names |
| AC-4 | web | `KnowledgeApiControllerTest#relationsEndpointIsEmptyForUnknownPaths` | 200 and three empty lists for an unknown path and for `../../etc/passwd` |
| AC-5 | component (vitest) | `kb-explorer/src/components/RelationsPanel.test.tsx` "groups outgoing relations by name"; unit `src/okf/relations.test.ts`; `src/services/api.test.ts` (URL) | heading "Relations (3)", each relation name once, targets by title under it |
| AC-6 | component | `src/App.test.tsx` "the relations panel opens a related document" | click → `readDocument` called with the target, body shown, URL has `?doc=` |
| AC-7 | component | `RelationsPanel.test.tsx` "shows unresolved targets as text and lists incoming relations" | unresolved is not a button and struck through; "Related from (1)" with source and relation name |
| AC-8 | component | `src/App.test.tsx` "the header shows the other names of a document"; `RelationsPanel.test.tsx` "renders nothing without relations" | "Also known as" with names; nothing rendered for an empty response; existing links test unchanged and passing |
| AC-9 | component | `src/App.test.tsx` "a failed relations request leaves the document, contents and links in place" | body, TOC and links shown; no "Relations" heading |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | No repository or domain names in code; tests use invented documents |
| P-02 | Knowledge repositories are read-only and confined | comply | The endpoint only reads the in-memory graph; `path` is canonicalised by the confined `DocumentRepository` and used as a lookup key, no content is read; test with `../../etc/passwd` |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | One new endpoint; no existing response or tool changes |
| P-04 | Retrieval changes are measured | n/a | Search, ranking, chunking and indexing are not touched |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Test per AC above, written before the code |
| P-06 | Simplicity and dependencies | comply | One endpoint, one component, one pure function; no dependency |
| P-07 | Observability and errors | comply | `log.info` like the sibling endpoints; no new error path on the server; the explorer degrades silently as the links panel does |
| P-08 | Documentation follows behaviour | comply | READMEs and ARCHITECTURE.md updated (below) |

## Knowledge Base Updates

- `kb-server/README.md` and `kb-server/docs/ARCHITECTURE.md`: the endpoint in the REST list.
- `kb-explorer/README.md`: relations panel and "Also known as" in the feature list and file tree.
