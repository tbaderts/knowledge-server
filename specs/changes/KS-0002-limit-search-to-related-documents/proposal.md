# Proposal — KS-0002: Limit search to related documents

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

KS-0001 gave documents typed relations and a tool to list them (`getRelatedKnowledge`). Search does
not use them yet. An agent that starts from one thing (a service, a concept, a use case) and wants
to know "what do the documents around it say about timeouts" has two poor options today:

- call `searchKnowledgeBase` over everything, where the top hits fill with loosely related sections
  from other areas and the useful one can drop below `topK`;
- call `getRelatedKnowledge`, then read every listed document in full and look for the passage
  itself.

The analysis kept with KS-0001 (`references/semantic-layer-for-rca.md`) names this the largest
precision gain: resolve the entity, take its neighbourhood, then search only there. The Goal asks
for exactly that: a `relatedTo` filter on `searchKnowledgeBase`, so a search can be limited to one
entity and the documents it relates to. Without it the relations help navigation but not retrieval.

## What Changes

All changes are additive (P-03).

- **`searchKnowledgeBase` gains two optional parameters.**
  - `relatedTo`: a document path, front matter `id` or name (resolved as in `getRelatedKnowledge`).
    The search then covers only that document and the documents related to it, in either
    direction.
  - `relatedDepth`: how many relation steps count as related, 1 (default) to 3.
- **The answer states the scope:** which document the search was limited to and how many documents
  were searched.
- **Clear answers instead of empty results** when the entity is unknown or the name is ambiguous.
- Documentation: READMEs and `kb-server/docs/ARCHITECTURE.md`.

Without `relatedTo` the tool behaves and answers exactly as before.

## Scope

### In scope

- The two parameters on the MCP tool `searchKnowledgeBase`, combined with the existing filters
  (all must match).
- Restricting both retrievers (keyword and semantic) to the scope before ranking, so `topK` is
  filled from the scope.
- Tests, including one that shows a related section is found although unrelated sections rank
  higher in an unrestricted search.

### Out of scope

- **The REST search endpoints and kb-explorer** (KS-0003 covers relations in the explorer).
- **Filtering by relation name or direction** in search. An agent that needs that precision lists
  the documents with `getRelatedKnowledge` first. Can be added later as further optional
  parameters.
- **Ranking changes:** no boost for closer documents, no change to scoring, fusion or chunking.
- **Any change to how relations are declared or resolved** (KS-0001).
- **Several entities in one call.**

## Acceptance Criteria

"The tool" is `searchKnowledgeBase`. A, B, C, D are documents that all contain the search term; A
declares a relation to B, B declares a relation to C, D has no relation to any of them.

- **AC-1** — Given the documents above, when the tool is called with the term and `relatedTo` =
  A's path, then every hit is a section of A or B, and no hit is from C or D; and when it is called
  with `relatedTo` = B's path, then the hits are from A, B and C only (incoming and outgoing
  relations both count).
- **AC-2** — Given A has `id: a-id` and `names: [A Short]`, when the tool is called with
  `relatedTo` = A's path, `a-id` or `a short`, then the three answers are identical.
- **AC-3** — Given the documents above, when the tool is called with `relatedTo` = A's path and
  `relatedDepth=2`, then hits from C are included and none from D; without `relatedDepth` C is not
  included; with `relatedDepth=9` the answer equals the one for 3 and states that the depth was
  limited to 3.
- **AC-4** — Given B has type `Guide` and A has type `Specification`, when the tool is called with
  `relatedTo` = A's path and `type=Guide`, then every hit is from B (the existing filters and the
  new one must all match).
- **AC-5** — Given at least 60 documents unrelated to A whose sections match the query better than
  B's section, so that B is not among the hits of an unrestricted search with `topK=5`, when the
  tool is called with the same query, `topK=5` and `relatedTo` = A's path, then B's section is among
  the hits.
- **AC-6** — Given a call with `relatedTo`, when it returns hits, then the answer names the
  document the search was limited to by its path and the number of documents searched; and given a
  document without any relation, when it is used as `relatedTo`, then only that document is
  searched and the answer says that it has no related documents.
- **AC-7** — Given no document has path, id or name `nope`, when the tool is called with
  `relatedTo=nope`, then the answer reports 0 results, names `nope`, points to
  `getKnowledgeBaseOverview` and no exception is thrown; and given two documents share the name
  `shared`, when the tool is called with `relatedTo=shared`, then the answer lists both candidate
  paths and returns no hits.
- **AC-8** — Given a call without `relatedTo` (absent or blank), when the tool answers, then the
  answer is identical to the answer of the code before this change for the same index and query;
  `relatedDepth` without `relatedTo` is ignored.
- **AC-9** — Given the sample repository's golden queries, when the retrieval eval runs after this
  change, then recall@5 and MRR are not lower than before it and the floors in the test are
  unchanged.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server |
| Contracts (OpenAPI / Avro) | MCP tool `searchKnowledgeBase`: two new optional parameters (`relatedTo`, `relatedDepth`); the answer gains a scope line only when `relatedTo` is used. Additive. No REST change. |
| Data (tables, migrations) | none. The index may store one more keyword field per section (the document path) to filter on; it is rebuilt at every start. |
| Events / Kafka topics | none |
| Consumers (kb-explorer, downstream) | kb-explorer: none. MCP clients see two more optional parameters; existing calls behave as before. |
| Knowledge base | `README.md`, `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md` |

## Open Questions

- [resolved] Does "related" include incoming relations? → assumption: yes, both directions, as
  `getRelatedKnowledge` lists by default. A runbook that applies to a service is exactly what a
  search around that service should cover.
- [resolved] Is the entity's own document part of the scope? → assumption: yes; the Goal says "one
  entity and the documents it relates to".
- [resolved] Is depth a parameter? → assumption: yes, `relatedDepth`, default 1, maximum 3, the
  same limits as `getRelatedKnowledge`. At depth above 1 each direction is followed separately, as
  that tool does.
- [resolved] What happens with an unknown or ambiguous `relatedTo`? → assumption: no search is run;
  the answer explains (AC-7). Silently searching everything would hide the mistake.
- [resolved] Are relation-name and direction filters part of this ticket? → assumption: no; out of
  scope above, compatible to add later.
- [deferred] Should closer documents rank higher than more distant ones? → safe to defer: it is a
  ranking change that needs its own eval data; the filter alone is useful and does not prejudge it.
