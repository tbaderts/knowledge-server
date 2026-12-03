# Design — KS-0002: Limit search to related documents

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

Paths are under `kb-server/src/main/java/io/kbserver/` unless they start elsewhere.

- **Search.** `kb/KnowledgeBaseTools.searchKnowledgeBase(query, topK, category, status, type, tag,
  repository)` validates its input, calls `index/KnowledgeIndexService.search(query, topK, category,
  status, type, tag, repository, mode)` and renders the hits as markdown. The service builds one
  Lucene filter query in `buildFilter(...)` (term filters on `category_f`, `status_f`, `type_f`,
  `tag_f`, `repository_f`) and passes it to both retrievers: as a `FILTER` clause of the BM25 query
  and as the pre-filter of `KnnFloatVectorQuery`. Each retriever returns
  `max(50, topK × 10)` candidates, which are fused by rank.
- **The index already has what the filter needs.** Every section is indexed with
  `new StringField("path", chunk.path(), Field.Store.YES)`: the document's portable path, exact,
  not analysed. No index change is needed.
- **Relations (KS-0001).** `docs/ConceptRelations` offers `lookup(reference)` (path, then id, then
  name; ambiguous names return candidates), `walk(path, direction, relationName, depth)` and
  `MAX_DEPTH = 3`. `KnowledgeBaseTools` already has it injected.
- **Closest example:** the `repository` filter added to `searchKnowledgeBase` earlier: a new
  optional parameter on the `@Tool` method, the previous signature kept as a plain Java overload,
  an early answer for an unknown value, and a filter term pushed into `buildFilter`. This change is
  its sibling.
- Read: `specs/project.md`, the policies, `kb-server/docs/ARCHITECTURE.md` §4.3, and KS-0001's
  design and `RelatedKnowledgeTool`.

## Approach

```mermaid
flowchart LR
    T["searchKnowledgeBase(…, relatedTo, relatedDepth)"] --> L["ConceptRelations.lookup"]
    L --> W["walk OUTGOING + walk INCOMING<br/>(depth 1..3)"]
    W --> S["scope = entity path + related paths"]
    S --> I["KnowledgeIndexService.search(…, paths, mode)"]
    I --> F["buildFilter: + TermInSetQuery(path)"]
    F --> B["BM25"] & V["vector"]
```

### `index/KnowledgeIndexService`

- New overload, the only one that does the work:

  ```java
  public SearchResponse search(String query, int topK, String category, String status,
                               String type, String tag, String repository,
                               Collection<String> paths, SearchMode mode)
  ```

  `paths == null` means no path restriction. The existing eight-argument method delegates with
  `paths = null`; all other overloads are untouched.
- `buildFilter` gets the `paths` argument: when not null it adds
  `new TermInSetQuery("path", <paths as BytesRef>)` as a `FILTER` clause. Paths are matched exactly
  (they come from `ConceptRelations`, whose paths are the same portable paths the index stores).
  An empty collection matches nothing.
- The literal `"path"` becomes a constant `FIELD_PATH` used for indexing, reading and filtering.

Because the filter is part of both retrievers' queries, the candidate window and `topK` are filled
from the scope (AC-5), and `totalMatches` counts sections in the scope.

### `kb/KnowledgeBaseTools.searchKnowledgeBase`

New `@Tool` method with nine parameters (signature under Contract Changes). The current
seven-parameter method loses its `@Tool` annotation and delegates with `relatedTo = null,
relatedDepth = null`; the six-parameter overload stays.

Steps added, after the empty-query and unknown-repository checks and before the search:

1. `relatedTo` blank or null → no scope; everything below is skipped and the code path is today's.
2. `ConceptRelations.Lookup lookup = conceptRelations.lookup(relatedTo.strip())`.
   - not found →

     ```markdown
     ## Knowledge base search: "<query>"
     Results: 0

     relatedTo: no document with path, id or name '<relatedTo>'.
     Use getKnowledgeBaseOverview() to list the documents.
     ```
   - ambiguous →

     ```markdown
     ## Knowledge base search: "<query>"
     Results: 0

     relatedTo '<relatedTo>' matches several documents. Search again with one of these paths:
     - `<path>`
     - `<path>`
     ```
3. `depth` = 1 when `relatedDepth` is null or < 1, otherwise `min(relatedDepth, MAX_DEPTH)`.
4. Scope = a `LinkedHashSet` with the entity's path, then the paths of every resolved entry of
   `walk(path, OUTGOING, null, depth)` and `walk(path, INCOMING, null, depth)`. Unresolved targets
   have no document and are skipped.
5. Search with the scope as `paths`.
6. Rendering: after the existing `Mode: …` line (which then ends with one newline instead of two),
   one scope line and a blank line:
   - with related documents:
     `Scope: \`<path>\` and its related documents (depth <d>): <n> documents in scope`
   - none: `Scope: \`<path>\` only: it has no related documents`
   - when `relatedDepth` was above the maximum, the line ends with
     ` · relatedDepth limited to 3 (the maximum)`.
7. When there are no hits and a scope was used, the suggestions list gets a third line:
   `- Drop relatedTo to search all documents`.
8. The `log.info` line gains `relatedTo` and `relatedDepth`.

The rest of the rendering (hits, further-matches line, read hint) is unchanged.

### Mapping to the proposal's What Changes

| Proposal bullet | Where |
|---|---|
| `relatedTo`, `relatedDepth` | `KnowledgeBaseTools.searchKnowledgeBase`, `KnowledgeIndexService.search` / `buildFilter` |
| The answer states the scope | step 6 |
| Clear answers for unknown or ambiguous entity | step 2 |
| Documentation | see Knowledge Base Updates |

## Contract Changes

MCP tool `searchKnowledgeBase`, additive (P-03): two optional parameters appended.

```java
public String searchKnowledgeBase(String query, Integer topK, String category, String status,
        String type, String tag,
        @ToolParam(required = false, description = "Limit results to one knowledge repository (see getKnowledgeBaseOverview)")
        String repository,
        @ToolParam(required = false, description = "Search only one document and the documents related to it: a document path, front matter id or name (see getRelatedKnowledge)")
        String relatedTo,
        @ToolParam(required = false, description = "With relatedTo: how many relation steps count as related, 1 (default) to 3")
        Integer relatedDepth)
```

The description gains, at the end of the filter list:

> relatedTo (a document path, id or name: search only that document and the documents related to
> it through typed relations, in both directions; relatedDepth, 1 to 3, widens that to documents
> further away). An unknown relatedTo gives no results and says so.

Answer text: a `Scope:` line only when `relatedTo` is used. No REST, resource or prompt change.

## Data & Persistence

None — the in-memory index keeps its fields; the existing `path` field is reused. Nothing is
persisted and nothing is migrated.

## Events & Messaging

None — the server has no events or messaging.

## Domain, State & Orchestration

No state. Validation and answers:

| Input | Answer |
|---|---|
| `relatedTo` null or blank | no scope; `relatedDepth` ignored; answer as today |
| `relatedTo` unknown | `Results: 0`, names the value, points to the overview; no search |
| `relatedTo` ambiguous | `Results: 0`, lists candidate paths; no search |
| `relatedDepth` null or < 1 | 1 |
| `relatedDepth` > 3 | 3, stated on the scope line |
| entity without relations | scope is that document; stated on the scope line |
| no hit in the scope | existing "No matches" text plus the suggestion to drop `relatedTo` |
| other filters given | all must match, as today |

The existing order is kept: empty query, then unknown repository, then `relatedTo`.

## Alternatives & Decisions

- **Decision — push the scope into the Lucene filter (`TermInSetQuery` on `path`).** Alternative:
  search everything and drop hits outside the scope afterwards. Rejected: each retriever returns
  only 50 candidates, so a related section that ranks below them globally would never be seen
  (AC-5), and `totalMatches` would be wrong.
- **Decision — reuse the indexed `path` field.** Alternative: a new lower-cased `path_f` field like
  the other filters. Rejected: paths are case-sensitive identifiers that `ConceptRelations` returns
  exactly as indexed; a second field would add index size for nothing.
- **Decision — the scope is computed in `KnowledgeBaseTools`, and the index service takes plain
  paths.** Alternative: give `KnowledgeIndexService` the entity and let it call `ConceptRelations`.
  Rejected: the service already depends on `ConceptRelations` only to invalidate it; resolving and
  the user-facing answers for unknown and ambiguous entities belong with the tool.
- **Decision — both directions, each walked separately, no relation-name filter** (approved in the
  proposal).
- **Decision — an unknown or ambiguous `relatedTo` runs no search** (approved in the proposal).
- **Decision — a new method overload instead of a parameter object.** The service already has five
  `search` overloads; a filter record would be cleaner but means touching about thirty call sites.
  Rejected for this ticket (P-06); noted as a possible refactor.
- **No new dependency.** `TermInSetQuery` is in `lucene-core`, already on the classpath.
- **Changed after the independent review.** (1) New test class `index/ScopedSearchTest`: the
  restriction is proven for the semantic and the hybrid retriever with stub embeddings, and it is
  proven to apply before the candidate window (a target ranked behind 60 other sections is found
  with `topK=5`). (2) The scope line says "<n> documents in scope" instead of "searched", because
  other filters and the default exclusion of deprecated documents can narrow the search further.
  (3) A document whose only relation targets are unresolved is searched alone, and the scope line
  says how many targets are unresolved. (4) The tool description got its missing comma.

## Risks & Mitigations

- **Unrestricted search changes by accident.** A characterisation test records the full answer of a
  search without `relatedTo` before any production change (AC-8); the retrieval eval runs before
  and after (AC-9).
- **Path mismatch between relations and index** (case, separators) would silently empty the scope.
  Both take their paths from `DocumentRepository` (`repository/…` with `/`); AC-1 runs through the
  real index, and the Spring context test searches the sample repository with `relatedTo`.
- **Large scopes.** A `TermInSetQuery` handles thousands of terms; a scope is at most the number of
  documents.
- **Deprecated documents in the scope** stay hidden unless `status=deprecated`, as in any search;
  the scope line counts documents in the scope, not hits.
- **Semantic retriever.** Tests run BM25-only (no Ollama). The vector query receives the same
  filter object through the existing code path, which the `repository` filter already exercises.

## Test Strategy

All in `kb-server/src/test/java/io/kbserver/`, JUnit 5, temporary repositories built by hand.
Fixture for the tool tests (new nested class `RelatedSearch` in `KnowledgeBaseToolsTest`, built with
the existing `buildTools`): A (Specification, `id: a-id`, `names: [A Short]`, relates to B), B
(Guide, relates to C), C, D (unrelated), all containing the word `plorbwire`; a document without
relations; a second repository with a document sharing the name `shared` with B; and 60 generated
documents that match a second query better than B does.

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#searchIsLimitedToTheEntityAndItsRelatedDocuments`; `index/KnowledgeIndexServiceTest#pathsRestrictTheSearch` | with A: citations of A and B only; with B: A, B and C, not D; at index level, hits only from the given paths and none for an empty set |
| AC-2 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#relatedToAcceptsPathIdOrName` | three answers are equal strings |
| AC-3 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#relatedDepthWidensTheScopeAndIsCapped` | depth 2 adds C, not D; default has no C; depth 9 equals depth 3 apart from the "limited" note |
| AC-4 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#otherFiltersStillApply` | with `type=Guide` only B is cited |
| AC-5 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#relatedSectionIsFoundBelowTheUnrestrictedTop` | unrestricted `topK=5` does not cite B; with `relatedTo` = A it does |
| AC-6 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#answerStatesTheScope` | scope line with the path and the document count; "only: it has no related documents" for a lonely document |
| AC-7 | unit | `kb/KnowledgeBaseToolsTest$RelatedSearch#unknownOrAmbiguousRelatedToRunsNoSearch` | full-text equality of both answers; no exception |
| AC-8 | unit | `kb/KnowledgeBaseToolsTest$Unchanged#searchWithoutRelatedToIsUnchanged` | full-text equality with the answer recorded from the code before the change; blank `relatedTo` and a stray `relatedDepth` give the same text |
| AC-9 | eval | `index/RetrievalEvalTest` (existing, floors untouched) | recall@5 and MRR at or above the values recorded before the change |

Also: `KbServerApplicationTests#relationToolIsRegisteredAndAnswers` is extended to assert that the
tool schema contains `relatedTo` and `relatedDepth` and that a scoped search over the sample
repository cites only documents in the scope.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | no names in code; tests use invented documents and the sample repository |
| P-02 | Knowledge repositories are read-only and confined | comply | `relatedTo` goes through `ConceptRelations.lookup`, which is confined (KS-0001); the scope is a set of known document paths used as index terms, never as file paths; a test passes `../../etc/passwd` |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | two optional parameters appended; answer changes only when they are used; characterisation test pins the rest; REST untouched |
| P-04 | Retrieval changes are measured | comply | search parameters change, so the eval is run before and after and both results go into verification.md; floors untouched; ranking, chunking and indexing are not changed |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | every AC has a named test above, written before its code; the characterisation test first of all |
| P-06 | Simplicity and dependencies | comply | one overload, one filter clause, one block in the tool; no library, no index field, no configuration |
| P-07 | Observability and errors | comply | SLF4J `log.info` with the new parameters; unknown and ambiguous values are answered as text, nothing is thrown |
| P-08 | Documentation follows behaviour | comply | root README, kb-server README and ARCHITECTURE.md updated in this ticket |

## Knowledge Base Updates

- `README.md`: the tools paragraph mentions `relatedTo` on `searchKnowledgeBase`.
- `kb-server/README.md`: the tool table row for `searchKnowledgeBase` gains `relatedTo?` and
  `relatedDepth?`; the Relations bullets gain an example.
- `kb-server/docs/ARCHITECTURE.md`: the tools table row; §4.3 (querying) says the scope is one more
  filter applied inside both retrievers; the "Relations between documents" subsection gains a
  sentence on scoped search.
