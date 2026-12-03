# Proposal — KS-0003: Show document relations in kb-explorer

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

KS-0001 gave documents `names` and typed `relations` in their front matter, and agents can use
them through MCP (`getRelatedKnowledge`, and since KS-0002 `searchKnowledgeBase(relatedTo=…)`).
People cannot see any of it. kb-explorer shows a document's markdown links and "Cited by" in the
right-hand panel, but not that a guide `constrains` a concept, which documents `depend on` the one
being read, or under which other names a document is known. The REST API that the explorer uses
has no endpoint for relations either.

This affects the people who write and review the knowledge: a relation that is misspelt, points at
nothing or points at the wrong document is invisible until an agent gets a poor answer. The Goal
asks for exactly this follow-up: show the typed relations of a document, and its names, in
kb-explorer, with the REST endpoint that needs.

## What Changes

All changes are additive (P-03).

- **New REST endpoint** `GET /api/kb/documents/relations?path=<document path>`. It returns the
  document's names, the relations it declares (relation name, target document or the text that
  matched nothing) and the relations other documents declare to it (relation name, source
  document).
- **kb-explorer, right-hand panel:** a "Relations" block above the existing links, with the
  relations the document declares grouped by relation name, and a "Related from" block with the
  relations pointing at it. Each entry opens its document. A target that matches no document is
  shown struck through, like a broken link today.
- **kb-explorer, document header:** the document's other names ("Also known as").
- Documentation: `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md` and the kb-explorer
  README list the endpoint and the panel.

Documents without names and relations look exactly as before.

## Scope

### In scope

- The endpoint above, for one document, one step, both directions.
- The two blocks in the panel and the names line in the header.
- Tests for the endpoint (kb-server) and for the panel and header (kb-explorer).

### Out of scope

- **A graph view** or any visualisation beyond lists.
- **More than one step** (`depth`), relation or type filters in the endpoint. The explorer follows
  relations by opening the next document.
- **Scoped search in the explorer** (`relatedTo` on the REST search endpoints).
- **Editing** relations or names. Repositories stay read-only (P-02).
- **Changes to the MCP tools** or to how relations are declared and resolved (KS-0001).
- **Changes to `GET /api/kb/documents`**: names are delivered by the new endpoint, not added to the
  document list.

## Acceptance Criteria

- **AC-1** — Given a document A that declares `uses: [B]` and `uses: [no-such-thing]`, when
  `GET /api/kb/documents/relations?path=<A>` is called, then the response is 200 with `outgoing`
  holding one entry with relation `uses`, target path of B and B's title, and one entry with
  relation `uses`, no target path and the text `no-such-thing`.
- **AC-2** — Given the same documents, when the endpoint is called for B, then `incoming` holds one
  entry with relation `uses` and the path and title of A, and `outgoing` is empty.
- **AC-3** — Given a document with `names: [Fines, Late fees]`, when the endpoint is called for it,
  then `names` is `["Fines", "Late fees"]`; for a document without names it is an empty list.
- **AC-4** — Given a path that names no document, or one that points outside the repositories
  (`../../etc/passwd`), when the endpoint is called, then the response is 200 with empty `names`,
  `outgoing` and `incoming`, as the links endpoint answers for unknown paths.
- **AC-5** — Given the explorer shows a document whose relations response has two outgoing
  relations named `depends on` and one named `constrains`, when the panel is rendered, then it
  shows a "Relations" block in which each relation name appears once, with its target documents
  listed under it by title, and the count of outgoing relations in the heading.
- **AC-6** — Given that panel, when the user clicks a related document, then the explorer opens
  that document (the URL names it and its content is shown).
- **AC-7** — Given a relations response with an unresolved target and one incoming relation, when
  the panel is rendered, then the unresolved target is shown as text that is not a button, and a
  "Related from" block lists the source document with its relation name.
- **AC-8** — Given a document whose relations response has names, when it is shown, then the
  header shows "Also known as" followed by the names; given a response with no names and no
  relations, then neither that line nor the two blocks are rendered, and the links panel is
  unchanged.
- **AC-9** — Given the relations request fails, when a document is shown, then the document, its
  table of contents and its links are still shown and no relations block appears.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server, kb-explorer |
| Contracts (OpenAPI / Avro) | One new REST endpoint, additive. No existing response changes. No OpenAPI file exists; the record in `KnowledgeApiController` and the type in `kb-explorer/src/types` are the contract. |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | kb-explorer only. An explorer talking to an older server gets 404 for the new endpoint and shows no relations (AC-9). |
| Knowledge base | `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md`, `kb-explorer/README.md` |

## Open Questions

- [resolved] Where do the names come from: the document list or the new endpoint? → assumption:
  the new endpoint, so `GET /api/kb/documents` stays as it is. Cheap to change later.
- [resolved] Should the endpoint walk several steps like `getRelatedKnowledge(depth)`? →
  assumption: no, one step; a person follows relations by opening documents.
- [resolved] How are incoming relations labelled, given relation names are free text with no
  inverse? → assumption: the name as declared, under a "Related from" heading, e.g. "Renewals ·
  constrains". The server does not invent inverse names (KS-0001: names are not interpreted).
