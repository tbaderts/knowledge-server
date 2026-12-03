# Proposal — KS-0001: Add semantic capabilities to knowledge server

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

The ticket Goal asks for "a semantic layer or semantic capabilities" on the knowledge server. The
requester's note in the ticket log (2026-12-03) narrows it: the server holds runbooks, specs and
other documents, but it does not cover how services relate to each other, which runbooks exist and
how they relate to common use cases. The layer must not be specific to root cause analysis, and it
is not a full ontology or object graph: it augments the server.

Today the server answers "find text like this" (`searchKnowledgeBase`) and "what links to this
page" (untyped markdown links, shown by `readKnowledgeBase` and `/api/kb/documents/links`). It
cannot answer "follow this relationship":

- A link from a runbook to a service page does not say whether the runbook *applies to* the
  service, *mentions* it or *replaces* another runbook. An agent has to read the prose and guess.
- There is no way to ask "what does X depend on", "what depends on X" or "which runbooks cover
  use case Y". Search returns similar text, not the related documents.
- A thing known under several names (a short name in a log line, a title in a document) is found
  only if the query happens to use the wording of the document. Front matter `id` is parsed and
  displayed but nothing can look a document up by it.
- "Which runbooks are there" needs a search query; the overview cannot be filtered by document
  type.

The earlier analysis (`references/semantic-layer-for-rca.md`) rates exactly these questions as
"poor" or "fails" for hybrid retrieval and recommends typed entities and relations declared in the
documents' front matter, with the documents staying the source of truth. Agents that use the server
(coding agents today, operations agents next) are affected: without this they infer relationships
from prose and present them as fact.

## What Changes

All changes are additive (P-03). Nothing existing is renamed or removed.

- **Typed relations in front matter.** A document may declare relations to other documents under a
  new optional front matter key `relations`: a mapping from a relation name to one or more targets,
  for example `relations: { dependsOn: [payments-db], ownedBy: team-payments }`. Relation names are
  free text chosen by the knowledge repository; the server knows none of them (P-01).
- **Entity identity.** A document is addressable by its existing front matter `id`, and by any of
  the names in a new optional key `names` (other names the same thing goes by), in addition to its
  path. A relation target and the entity argument of the new tool accept any of the three.
- **New MCP tool `getRelatedKnowledge(entity, relation?, direction?, type?, depth?)`.** It returns
  the documents related to an entity as a markdown list grouped by relation and direction
  (outgoing: declared by the entity; incoming: declared by others and pointing at it). Each entry
  carries the citation path, title, type and status, so it is one `readKnowledgeBase` call away.
- **`readKnowledgeBase` (whole document)** shows the document's names and its outgoing and incoming
  relations next to the links it already shows.
- **`getKnowledgeBaseOverview`** gets an optional `type` parameter that limits the listing to
  documents of one type (for example all runbooks).
- **Sample repository and documentation.** `examples/sample-knowledge` gains relations so that
  tests and demos can show the feature; the READMEs and `kb-server/docs/ARCHITECTURE.md` describe
  the new keys, the tool and the parameter.

## Scope

### In scope

- Parsing `relations` and `names` from front matter, for every configured repository.
- Resolving targets and entity arguments by path, `id` or name; relations across repositories.
- The relation graph in memory, rebuilt with the index (startup snapshot, like the link graph).
- The tool, the two tool extensions and their error answers described above.
- Reporting unresolved relation targets in the tool output instead of failing.
- Sample data, tests and documentation.

### Out of scope

- **A formal ontology** (RDF, OWL, SHACL, reasoners) and **a graph database** or any other new
  store or infrastructure component.
- **A fixed vocabulary.** The server defines no entity types and no relation names, and does not
  validate them against a schema. Validating front matter in CI belongs to the knowledge
  repository's own tooling.
- **Anything specific to root cause analysis:** resolving telemetry label sets, live topology from
  traces, change events, blast-radius ranking, causal rules.
- **Inference.** No inverse or transitive relations are derived beyond walking the declared ones up
  to the requested depth.
- **Extracting relations from prose** with a language model.
- **Search changes.** `searchKnowledgeBase` keeps its parameters and ranking; a "search only within
  what is related to X" filter is a follow-up ticket (it changes retrieval and needs its own eval,
  P-04).
- **kb-explorer and the REST API.** Showing relations in the UI, and the endpoint it would need,
  are a follow-up ticket.
- **Writing to knowledge repositories** (P-02) and re-indexing while the server runs.

## Acceptance Criteria

In the criteria, "the tool" is `getRelatedKnowledge`, and A, B, C are documents in configured
repositories.

- **AC-1** — Given A declares `relations: { dependsOn: [<id of B>] }` and B has that `id`, when the
  tool is called with A's path, then the answer lists B under outgoing `dependsOn` with B's citation
  path, title, type and status; and when it is called with B's path, then the answer lists A under
  incoming `dependsOn`.
- **AC-2** — Given B has `id: b-id` and `names: [B Short]`, when relation targets in three other
  documents name B by its path, by `b-id` and by `b short` (different case), then all three
  relations resolve to B; and when the tool is called with entity `b-id`, `B Short` or B's path,
  then the three answers are identical.
- **AC-3** — Given B has incoming relations `appliesTo` from a document of type `Runbook` and
  `dependsOn` from a document of type `Service`, when the tool is called for B with
  `relation=appliesTo`, or with `type=Runbook`, or with `direction=outgoing`, then the answer
  contains only the entries that match the filter; a filter that matches nothing gives an answer
  that says so and lists the relation names that exist for B.
- **AC-4** — Given A `dependsOn` B, B `dependsOn` C and C `dependsOn` A, when the tool is called
  for A with `relation=dependsOn`, `direction=outgoing`, `depth=2`, then B is listed at distance 1
  and C at distance 2, each document once, and the call returns; without `depth` only B is listed;
  a `depth` above the documented maximum is answered as the maximum, and the answer states it.
- **AC-5** — Given A declares a relation to a target that matches no document, and a document D
  whose `relations` value is not a mapping, when the server starts and the tool is called for A,
  then the server starts, the unknown target is listed as unresolved with the text as written, A's
  other relations are listed normally, and D is still returned by `readKnowledgeBase` and
  `searchKnowledgeBase`.
- **AC-6** — Given no document has path, id or name `nope`, when the tool is called with entity
  `nope`, then it returns a tool error message that names `nope` and points to
  `getKnowledgeBaseOverview`, without throwing; and given two documents in different repositories
  share the name `shared`, when the tool is called with entity `shared`, then the answer lists both
  candidates by path and asks for the path, and returns no relations.
- **AC-7** — Given A has names and outgoing and incoming relations, when `readKnowledgeBase` is
  called with A's path and no anchor, then the answer contains A's names and both groups of
  relations with the related documents' paths; and given a document without `relations` and
  `names` that nothing points at, when it is read, then the answer is identical to the answer
  before this change.
- **AC-8** — Given documents of types `Guide` and `Specification`, when `getKnowledgeBaseOverview`
  is called with `type=guide`, then only documents of type `Guide` are listed (case-insensitive);
  when it is called with a type no document has, then the answer lists the known types; when it is
  called without `type`, then the answer is identical to the answer before this change.
- **AC-9** — Given the sample repository's golden queries, when the retrieval eval runs after this
  change, then recall@5 and MRR are not lower than before it and the floors in the test are
  unchanged.
- **AC-10** — Given a relation named with an arbitrary word that appears nowhere in the server's
  code (for example `zzRelates`), when the tool is called for the declaring document, then the
  relation is listed under that name; and `RepositoryNeutralityTest` passes.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server |
| Contracts (OpenAPI / Avro) | MCP tools, additive: new tool `getRelatedKnowledge`; new optional parameter `type` on `getKnowledgeBaseOverview`; `readKnowledgeBase` whole-document answers gain a names line and a relations block when present. No REST change. |
| Data (tables, migrations) | none. Two new optional front matter keys (`relations`, `names`) read from knowledge repositories; nothing is persisted. |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | kb-explorer: none. MCP clients: a fourth knowledge tool appears in the tool list; existing calls behave as before. Consumer repositories can start adding `relations` and `names` to their documents; if they validate front matter against a schema, that schema has to allow the two keys (follow-up in those repositories). |
| Knowledge base | `README.md`, `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md`; `examples/sample-knowledge` documents gain relations. |

## Open Questions

- [resolved] Does the server define the entity types and relation names (Service, Runbook,
  dependsOn, …)? → assumption: no. They are free text from the documents, because the Goal context
  says the layer must not be specific to one use, and P-01 forbids domain knowledge in the server.
  A repository can adopt a vocabulary by convention and check it in its own CI.
- [resolved] Is the entity-restricted search ("search only in what is related to X") part of this
  ticket? → assumption: no, follow-up ticket. This ticket delivers the relations and the way to
  walk them; an agent can already combine the tool with `searchKnowledgeBase`. Cheap to add later
  because it builds on the same graph.
- [resolved] Are the UI and a REST endpoint part of this ticket? → assumption: no, follow-up
  ticket. The requester's concern is what agents can ask; the explorer keeps working unchanged.
- [resolved] Does the existing `aliases` key double as the list of other names? → assumption: no.
  `aliases` means former ids of a moved document and resolves reads of old paths; a separate
  `names` key keeps that meaning intact.
- [resolved] What is the maximum `depth`? → assumption: 3, default 1. Enough for "what depends on
  this, and on that"; larger walks on a hand-curated graph flood the answer.
- [deferred] The Goal text in `ticket.md` is still the one-line version; the scope limits live in
  the ticket log note of 2026-12-03. → safe to defer: this proposal restates them under Why and
  Out of scope, and the approval of this proposal confirms them. The requester can extend the Goal
  at any time.
