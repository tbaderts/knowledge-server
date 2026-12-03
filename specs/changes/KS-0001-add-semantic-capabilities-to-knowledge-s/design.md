# Design — KS-0001: Add semantic capabilities to knowledge server

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

All paths below are under `kb-server/src/main/java/io/kbserver/` unless they start elsewhere.

- **Documents and metadata.** `docs/DocumentRepository.java` lists the documents of every available
  repository (`listAll()` → `DocMeta` with `path`, `concept`, `repository`, `okf`). `okf` is an
  `OkfMetadata` derived from the YAML front matter (`docs/FrontMatter.java`, SnakeYAML safe
  constructor; unparseable front matter leaves `data` null and the document usable). `id` is already
  a field of `OkfMetadata`; it is displayed and nothing looks documents up by it. `aliases` means
  former ids of a moved document (`DocumentRepository.resolveAlias`).
- **The closest existing example** is the link graph, `docs/ConceptLinks.java`: a `@Component` that
  reads every document once, builds outgoing links and backlinks, caches the graph in a volatile
  field and drops it in `invalidate()`, which `index/KnowledgeIndexService.rebuild()` calls. Broken
  links are kept and marked, never an error. The new relation graph is designed as its sibling.
- **Tools.** `kb/KnowledgeBaseTools.java` holds the three knowledge tools as `@Tool` methods that
  return markdown strings and answer errors as `Error: …` text (never throw). Whole-document reads
  append `linksSection(path)` ("Links", "Cited by"). `kb/McpToolsConfig.java` registers the tool
  objects. The overview has `repository`, `category` and `detailed` parameters.
- **Tests.** `KnowledgeBaseToolsTest` builds the tools by hand over a `@TempDir` repository
  (`new KnowledgeBaseTools(index, repository, parser, links)`); `ConceptLinksTest` does the same for
  the link graph; `IndexTestSupport.buildIndex` wires an index for the retrieval eval.
- Read: `specs/project.md`, `specs/policies/architecture-policies.md`, `kb-server/docs/ARCHITECTURE.md`,
  `kb-server/README.md`, root `README.md`, and `references/semantic-layer-for-rca.md` (Option 2).

## Approach

Three additions, all in kb-server, no new dependency.

```mermaid
flowchart LR
    FM["front matter<br/>id · names · relations"] --> CR["docs.ConceptRelations<br/>(new, sibling of ConceptLinks)"]
    DR["DocumentRepository.listAll()"] --> CR
    CR --> RT["kb.RelatedKnowledgeTool<br/>(new) getRelatedKnowledge"]
    CR --> KBT["kb.KnowledgeBaseTools<br/>readKnowledgeBase: names + relations block"]
    KBT --> OV["getKnowledgeBaseOverview(type)"]
    IDX["KnowledgeIndexService.rebuild()"] -. invalidate .-> CR
```

### 1. `docs/ConceptRelations` (new `@Component`)

Built on first use from `DocumentRepository.listAll()` and cached until `invalidate()`, exactly like
`ConceptLinks` (double-checked volatile field, `synchronized invalidate()`).
`KnowledgeIndexService.rebuild()` calls `conceptRelations.invalidate()` next to
`conceptLinks.invalidate()`; its constructor gets the extra parameter.

Types (nested records):

```java
/** A document as a relation endpoint. */
public record Entity(String path, String repository, String id, List<String> names,
                     String title, String type, String status) {}

/** One declared relation. target is null when the reference matched no document. */
public record Relation(String name, String source, String target, String targetText) {
    public boolean resolved() { return target != null; }
}

/** Result of looking an entity up from user input. */
public record Lookup(Entity entity, List<Entity> candidates) {}   // entity null: not found (candidates empty) or ambiguous

/** One document reached by a walk. */
public record Related(String relation, Direction direction, Entity entity, String unresolvedText,
                      int distance, String via) {}                // via: path of the document one step closer, null at distance 1

public enum Direction { OUTGOING, INCOMING }
```

Public methods:

```java
Lookup lookup(String reference);                       // path, id or name
Optional<Entity> entity(String path);
List<Relation> outgoing(String path);                  // declared by the document, in declaration order
List<Relation> incoming(String path);                  // resolved relations pointing at it, sorted by relation name, then source path
List<Related> walk(String path, Direction direction, String relationName, int depth);
void invalidate();
static final int MAX_DEPTH = 3;
```

**Building the graph.** For each `DocMeta` with `concept() == true` (so not `index.md`/`log.md`):

- `Entity` from `DocMeta`: `path`, `repository`, `okf.id()`, `okf.title()`, `okf.type()`,
  `status()`; `names` from the front matter.
- The front matter is read again through `documentRepository.readContent(path)` +
  `FrontMatter.parse` (as `ConceptLinks` reads bodies). `OkfMetadata` and `DocMeta` are not
  extended, so the REST responses that serialise them stay as they are.
- `names`: a YAML list of scalars, or one scalar; blank entries dropped. Anything else: no names.
- `relations`: must be a YAML mapping. Each key is a relation name (kept as written, trimmed);
  each value is one scalar or a list of scalars, each a target reference. A value that is a mapping
  or a list entry that is not a scalar is skipped. If `relations` is not a mapping it is ignored
  with a `log.debug`, and the document is otherwise unaffected. An unreadable document is skipped
  with a `log.debug`.
- After all entities are known, each target reference is resolved (below). A relation whose target
  is the declaring document itself is dropped. Duplicate (name, target) pairs of one document are
  kept once.
- One `log.info("[Relations] Relation graph built: {} documents, {} relations, {} unresolved")`.

**Resolving a reference.** Pure string matching against the known entities; the file system is
never touched with the reference, so a reference cannot escape a repository (P-02).

A *relation target* `ref` declared in document `S` of repository `R` resolves to the first hit of:

1. a path: `ref` (with `\` → `/`; `.md` appended when missing) tried as
   (a) a portable path `<repository>/<path>`,
   (b) `/x/y` → `R/x/y` (relative to the repository root, the OKF link rule),
   (c) relative to the folder of `S`, normalised (`..` segments resolved on the string);
2. an `id` equal to `ref`, ignoring case;
3. a name equal to `ref`, ignoring case.

For steps 2 and 3: if exactly one document of `R` matches, it wins; otherwise if exactly one
document over all repositories matches, it wins; otherwise the step does not resolve. A reference
that no step resolves gives a `Relation` with `target == null` and `targetText == ref`.

An *entity argument* (`lookup`) uses: 1. a path, canonicalised like `ConceptLinks.canonical` does
(`documentRepository.resolveAgainstBases` + `relativize`, which is confined to the repositories),
also tried with `.md` appended; 2. `id`, ignoring case; 3. name, ignoring case. In steps 2 and 3
one match is the entity; several matches return `Lookup(null, candidates)` sorted by path and the
search stops there; no match continues with the next step.

**Walking.** `walk(path, direction, relationName, depth)` is a breadth-first walk in one direction,
following only relations whose name equals `relationName` ignoring case (all when null). The start
document is marked visited and never listed. Each resolved document is listed once, at its shortest
distance, with `via` = the document it was reached from. Unresolved targets are listed only at
distance 1 of an outgoing walk. `depth` is clamped to `1..MAX_DEPTH` by the caller. The visited set
makes cycles terminate.

### 2. `kb/RelatedKnowledgeTool` (new `@Component`, registered in `McpToolsConfig`)

One `@Tool` method; signature under Contract Changes. Behaviour:

1. Blank `entity` → `Error: entity must be provided (a document path, id or name).`
2. `direction`: null/blank → both; `outgoing`, `incoming`, `both` ignoring case; anything else →
   `Error: direction must be 'outgoing', 'incoming' or 'both'.`
3. `lookup(entity)`:
   - not found → `Error: no document with path, id or name '<entity>'.\nUse getKnowledgeBaseOverview() to list the documents.`
   - ambiguous → `'<entity>' matches several documents. Call getRelatedKnowledge again with one of these paths:` followed by one `- \`path\` — title · type` line per candidate. No relations are listed.
4. `depth`: null or < 1 → 1; > 3 → 3, and the answer carries the line
   `_depth limited to 3 (the maximum)._`.
5. Walk each requested direction, then drop entries whose document type does not equal `type`
   ignoring case (when `type` is given; unresolved entries are dropped too).
6. Render:

```markdown
## Related knowledge: `sample/concepts/loan-lifecycle.md`
Loan Lifecycle · Specification · stable · Id: loan-lifecycle · Names: Loans

### Outgoing
#### dependsOn
- `sample/concepts/catalogue.md` — Catalogue · Specification · stable
- `sample/concepts/membership.md` — Membership · Specification · stable · distance 2 via `sample/concepts/catalogue.md`
- `no-such-thing` (unresolved: no single document has this path, id or name)

### Incoming
#### explains
- `sample/guides/renewals.md` — Renewing a Loan · Guide · stable

To read a document in full: `readKnowledgeBase(path)`.
```

   The second line lists what is known of title, type, status, `Id:` and `Names:`. A direction
   without entries is left out. Within a direction, relations are in order of first appearance and
   entries in walk order. The ` · distance n via …` suffix appears only for distance > 1.
7. Nothing to list:
   - the entity has no relations at all → `No relations declared for or pointing at this document.`
   - filters removed everything → `No related documents match the filter (<filters as given>).`
     followed by `Relations of this document: outgoing dependsOn (2), incoming explains (1)`
     (distance-1 counts, unfiltered).
8. `log.info("[MCP] getRelatedKnowledge entity={} relation={} direction={} type={} depth={}")`.
   Any unexpected `RuntimeException` is caught and answered as `Error: <message>` (P-07).

### 3. Changes in `kb/KnowledgeBaseTools`

Constructor gets `ConceptRelations` as fifth parameter.

- **`readKnowledgeBase`, whole document only.**
  - When the read starts at offset 0 and the document has names: a line `**Names:** a, b` and a
    blank line, after the `**Repository:**` line.
  - When the whole document is returned (same condition as `linksSection`) and the document has
    outgoing or incoming relations: after the links section and before the section outline,

    ```markdown


    ---
    ### Relations
    - dependsOn → `sample/concepts/catalogue.md`
    - dependsOn → no-such-thing (unresolved)
    - explains ← `sample/guides/renewals.md`
    Use `getRelatedKnowledge(entity)` to filter them or to walk further.
    ```

    Outgoing first (declaration order), then incoming. Documents with neither names nor relations
    get byte-for-byte the answer they get today.
  - The tool description gains one sentence saying so.
- **`getKnowledgeBaseOverview`.** New `@Tool` method with a fourth parameter `type`; the current
  three-parameter method stays as a plain Java overload delegating with `type = null` (the pattern
  `searchKnowledgeBase` already uses).
  - `type` given: after the repository and category filters, keep documents whose `okf.type()`
    equals it ignoring case.
  - No document left → `No documents of type '<type>'. Types: <sorted distinct types of the documents after the repository and category filters>` and return (like the unknown-category answer).
  - The `- Filter:` line gains `type <type as given>`; the "matching the filter" wording applies as
    for the other filters; a repository with no matching document is skipped, as for `category`.
  - `type` null/blank: the code path is the current one.

### Mapping to the proposal's What Changes

| Proposal bullet | Where |
|---|---|
| Typed relations in front matter | `ConceptRelations` build |
| Entity identity (`id`, `names`, path) | `ConceptRelations` resolve / `lookup` |
| `getRelatedKnowledge` | `RelatedKnowledgeTool`, `McpToolsConfig` |
| `readKnowledgeBase` shows names and relations | `KnowledgeBaseTools.readWholeDoc` |
| `getKnowledgeBaseOverview(type)` | `KnowledgeBaseTools.getKnowledgeBaseOverview` |
| Sample repository and documentation | `examples/sample-knowledge`, READMEs, `ARCHITECTURE.md` |

### Sample repository

Front matter only; no body text changes, no new files, so the retrieval eval sees the same text.

| Document | Added |
|---|---|
| `concepts/loan-lifecycle.md` | `id: loan-lifecycle`, `names: [Loans, Borrowing]`, `relations: { dependsOn: [catalogue, membership] }` |
| `concepts/late-fees.md` | `id: late-fees`, `names: [Fines]`, `relations: { dependsOn: [loan-lifecycle] }` |
| `concepts/reservations.md` | `id: reservations`, `relations: { dependsOn: [catalogue, membership] }` |
| `concepts/catalogue.md` | `id: catalogue` |
| `concepts/membership.md` | `id: membership` |
| `guides/renewals.md` | `relations: { explains: [loan-lifecycle], constrainedBy: [Fines] }` |
| `decisions/ADR-001-event-log-for-loans.md` | `relations: { decides: [loan-lifecycle] }` |
| `decisions/ADR-002-catalogue-search-engine.md` | `relations: { decides: [/concepts/catalogue.md] }` |

(Existing ids or keys in those files are kept; if a file already has an `id`, the relations use it.)

## Contract Changes

MCP tools only; all additive (P-03). No REST, resource or prompt change.

**New tool**

```java
@Tool(name = "getRelatedKnowledge", resultConverter = PlainTextResultConverter.class, description = """
        List the documents related to one document through the typed relations declared in front matter \
        ('relations: { <name>: [<target>, ...] }'), in both directions: outgoing (declared by the document) \
        and incoming (declared by other documents and pointing at it). \
        'entity' is a document path as returned by the other tools, or a document's front matter 'id', \
        or one of its 'names' (case-insensitive). Relation names are defined by the knowledge repositories, \
        not by the server; call it without filters first to see which exist for a document. \
        Optional filters: relation (one relation name), direction ('outgoing', 'incoming' or 'both', default both), \
        type (document type of the related documents, e.g. 'Guide'). depth (default 1, maximum 3) follows the \
        relations further, in one direction at a time; a document is listed at its shortest distance, \
        once per relation name that reaches it there. \
        Targets that match no document, or several, are listed as unresolved. \
        To read a listed document, pass its path to readKnowledgeBase.""")
public String getRelatedKnowledge(
        @ToolParam(description = "Document path, id or name") String entity,
        @ToolParam(required = false, description = "Only this relation name") String relation,
        @ToolParam(required = false, description = "'outgoing', 'incoming' or 'both' (default)") String direction,
        @ToolParam(required = false, description = "Only related documents of this type") String type,
        @ToolParam(required = false, description = "How many steps to follow, 1 (default) to 3") Integer depth)
```

**Changed tool: `getKnowledgeBaseOverview`** gains one optional parameter; the description gains
"type (one document type, e.g. 'Guide')" in its list of filters.

```java
@ToolParam(required = false, description = "Limit the overview to documents of one type (front matter 'type', case-insensitive)")
String type
```

**Changed tool output: `readKnowledgeBase`** whole-document answers may contain a `**Names:**`
line and a `### Relations` block (see Approach). Absent when the document has neither.

**Front matter (read, never written):**

```yaml
names: [Loans, Borrowing]          # optional: other names of the same thing; list or single value
relations:                         # optional: mapping relation name -> one target or a list
  dependsOn: [catalogue, membership]
  ownedBy: /teams/desk.md          # a target is a path, an id or a name
```

## Data & Persistence

None — nothing is persisted. The relation graph lives in memory and is rebuilt from the documents
with the index (startup snapshot). The two front matter keys are optional; documents without them
behave as before, so there is nothing to migrate.

## Events & Messaging

None — the server has no events or messaging.

## Domain, State & Orchestration

No state machine. Validation and error answers:

| Input | Answer |
|---|---|
| `entity` blank | `Error: entity must be provided (a document path, id or name).` |
| `entity` unknown | `Error: no document with path, id or name '<entity>'.` + overview hint |
| `entity` ambiguous | candidates by path, no relations |
| `direction` not one of the three | `Error: direction must be 'outgoing', 'incoming' or 'both'.` |
| `depth` < 1 or null | treated as 1 |
| `depth` > 3 | treated as 3, stated in the answer |
| filters match nothing | says so, lists the document's relation names with counts |
| relation target unknown or ambiguous | listed as unresolved with the text as written |
| `relations` not a mapping, value not scalar/list | ignored, document served normally |
| overview `type` unknown | `No documents of type '<type>'. Types: …` |

## Alternatives & Decisions

- **Decision — relations are declared in front matter and held in an in-memory graph rebuilt from
  the documents.** Alternatives: a graph database or Postgres/AGE; an RDF store with SHACL/OWL.
  Rejected: both add infrastructure and a second source of truth, against the ticket's scope note
  ("not a full ontology or object graph"), P-06 and the server's "embedded, no external services"
  principle. A few hundred documents fit a `Map` walk.
- **Decision — free vocabulary.** The server interprets no relation name and no type. Alternative:
  a built-in or configurable schema (types, allowed relations, inverse names). Rejected for this
  ticket: P-01, and the approved proposal resolves it this way; a repository can validate in its
  own CI.
- **Decision — a new class `ConceptRelations` beside `ConceptLinks`, not an extension of it.**
  Links are untyped, come from the body and resolve by path only; relations are typed, come from
  front matter and resolve by identity. Merging them would change `LinksResponse` semantics for
  kb-explorer. Rejected alternative: typed links in the body (`[text](x.md "dependsOn")`), which
  would overload link titles and need a body parser change.
- **Decision — `ConceptRelations` parses the front matter itself rather than adding `names` and
  `relations` to `OkfMetadata`.** `OkfMetadata` is serialised in REST document listings; adding
  fields there would be a REST change the proposal excludes. Cost: each document is read once more
  at graph build, as `ConceptLinks` already does.
- **Decision — the tool lives in its own class `RelatedKnowledgeTool`.** `KnowledgeBaseTools` is
  already 580 lines; the new tool shares nothing with search rendering. Rejected: a fourth method
  in `KnowledgeBaseTools`.
- **Decision — same repository first when an id or name is ambiguous in a relation target; no
  guessing for the tool's entity argument.** A document most likely means its own repository's
  entity; a caller of the tool has no "own" repository, so it gets the candidates.
- **Decision — walks go one direction at a time.** Mixing directions at depth > 1 ("what depends on
  what my dependency depends on") returns loosely related documents and is hard to explain in the
  answer. Rejected: undirected neighbourhood.
- **Decision — `MAX_DEPTH = 3`, default 1** (approved in the proposal).
- **Decision — invalidation through `KnowledgeIndexService.rebuild()`**, as for `ConceptLinks`,
  which adds a constructor parameter and touches the five test call sites. Rejected: building once
  in a constructor (a later `rebuild()` would leave a stale graph) and a Spring event (new mechanism
  for one call).
- **No new dependency, no build change.**
- **Changed during implementation — a walk lists a document once per relation name, not once in
  all.** When a document reaches the same target over two relation names at the same distance
  (A `dependsOn` B and A `zzRelates` B), listing B only once would hide the second relation, which
  AC-10 requires to be visible. A document is still listed only at its shortest distance, and never
  twice under the same relation name, so AC-4 holds as written.
- **Changed after the independent review.** (1) The tool description and the unresolved wording
  now say what the code does: a document is listed once per relation name, and an unresolved
  target is one that matches no *single* document (unknown or ambiguous). (2) A path typed in
  another case on a file system that ignores case (Windows) is matched to the document's path as
  written on disk, so `readKnowledgeBase` and `getRelatedKnowledge` agree on which paths they
  accept. (3) An exception without a message is answered with its class name, not `Error: null`.
- **Changed during implementation — `RepositoryNeutralityTest` skips the top-level `specs/` folder.**
  The test failed before this ticket: it scanned the spec workflow files (installed from another
  repository, committed in `a90968b`), which name that repository. The ticket was blocked on it and
  the requester chose this option (ticket log, 2026-12-03). P-01's rule is about kb-server and
  kb-explorer; those, the examples and the READMEs are still scanned. Rejected: rewording the spec
  engine files here (they are an installed copy), and leaving the test red.

## Risks & Mitigations

- **Existing answers change by accident.** The read and overview answers are covered by
  characterisation tests written against the current code before any production change (AC-7,
  AC-8), comparing the full text.
- **Ambiguous names resolve to the wrong document.** Ids win over names, the same repository wins
  over others, and anything still ambiguous is reported, never guessed.
- **Large answers at depth 3.** Depth is capped, each document is listed once, one line per
  document. If a repository proves this too large, a result limit is a compatible addition.
- **Tool-list change for MCP clients.** A fourth tool appears; some clients cache tool lists until
  reconnect. Documented in the README; existing calls are unaffected.
- **Windows paths and line endings.** References are normalised (`\` → `/`), and front matter
  parsing is the existing `FrontMatter.parse`; a test uses a CRLF document.
- **Front matter schema checks in consumer repositories** may reject the new keys. Named in the
  proposal's Impact; follow-up note for those repositories at verification.
- **Retrieval.** Front matter is blanked before indexing, so indexed text does not change; the
  eval runs anyway (AC-9).

## Test Strategy

All in `kb-server/src/test/java/io/kbserver/`, JUnit 5, `@TempDir` repositories built by hand like
`ConceptLinksTest` and `KnowledgeBaseToolsTest`. "unit" here means the real classes over a temporary
repository, without a Spring context.

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | unit | `kb/RelatedKnowledgeToolTest#listsOutgoingAndIncomingRelations` (new); `docs/ConceptRelationsTest#buildsOutgoingAndIncoming` (new) | A's answer lists B under Outgoing/dependsOn with path, title, type, status; B's answer lists A under Incoming/dependsOn |
| AC-2 | unit | `docs/ConceptRelationsTest#resolvesTargetsByPathIdAndName`; `kb/RelatedKnowledgeToolTest#entityByPathIdOrNameGivesSameAnswer` | three targets (path, id, name in another case) resolve to B; three tool calls return equal strings |
| AC-3 | unit | `kb/RelatedKnowledgeToolTest#filtersByRelationTypeAndDirection`, `#filterMatchingNothingListsRelationNames` | each filter leaves only matching entries; the empty case names B's relations |
| AC-4 | unit | `docs/ConceptRelationsTest#walkStopsOnCyclesAndListsEachDocumentOnce`; `kb/RelatedKnowledgeToolTest#depthFollowsRelationsAndIsCapped` | A→B→C→A: depth 2 gives B (1) and C (2, via B) once each; no depth gives B only; depth 9 answers as 3 and says so |
| AC-5 | unit + Spring | `docs/ConceptRelationsTest#keepsUnresolvedTargetsAndIgnoresMalformedRelations`; `kb/RelatedKnowledgeToolTest#unresolvedTargetIsListedAndOtherRelationsStay`; `kb/KnowledgeBaseToolsTest#documentWithMalformedRelationsIsStillServed`; `KbServerApplicationTests#relationToolIsRegisteredAndAnswers` (new method) | unresolved text listed, other relations present; D read and found by search; context starts with the sample repository and the tool bean answers |
| AC-6 | unit | `kb/RelatedKnowledgeToolTest#unknownEntityIsAToolError`, `#ambiguousNameListsCandidates` | error text names `nope` and the overview tool, no exception; two candidate paths, no relation headings |
| AC-7 | unit | `kb/KnowledgeBaseToolsTest#wholeDocumentShowsNamesAndRelations`, `#readOfDocumentWithoutRelationsIsUnchanged` | names line and both relation directions with paths; full-text equality with the answer recorded from the current code |
| AC-8 | unit | `kb/KnowledgeBaseToolsTest#overviewFiltersByType`, `#overviewWithUnknownTypeListsKnownTypes`, `#overviewWithoutTypeIsUnchanged` | only Guide documents with `type=guide`; known types listed; full-text equality (with the `Indexed at` line and size figure normalised) with the answer recorded from the current code |
| AC-9 | eval | `index/RetrievalEvalTest` (existing, floors untouched) | recall@5 and MRR at or above the values recorded before the change |
| AC-10 | unit + repo scan | `kb/RelatedKnowledgeToolTest#arbitraryRelationNameIsListed`; `RepositoryNeutralityTest#noOmsReferencesInRepository` (existing) | relation `zzRelates` listed under that name; neutrality scan passes |

Order: the two "unchanged" characterisation tests (AC-7, AC-8) are written first and pass against
the current code; then the graph tests, then the tool tests, each before its implementation.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | relation names and types come only from documents; tests use invented names and the sample repository; `RepositoryNeutralityTest` stays green |
| P-02 | Knowledge repositories are read-only and confined | comply | nothing is written; references are matched against the in-memory list of known documents, and path lookups go through `resolveAgainstBases`, which is confined; a test passes `../` references |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | one new tool, one new optional parameter, additive output; no rename or removal; REST untouched; characterisation tests pin the unchanged answers |
| P-04 | Retrieval changes are measured | comply | indexing, chunking and ranking are not changed; the eval is run before and after and both results recorded in verification.md; floors untouched |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | every AC has a named test above; tests are written before the code they cover |
| P-06 | Simplicity and dependencies | comply | two new classes, no library, no infrastructure, no configuration key |
| P-07 | Observability and errors | comply | SLF4J `log.info`/`log.debug` only; the tool answers `Error: …` text and never throws |
| P-08 | Documentation follows behaviour | comply | root `README.md`, `kb-server/README.md` and `kb-server/docs/ARCHITECTURE.md` updated in this ticket; consumer note in the follow-ups |

## Knowledge Base Updates

This repository has no separate knowledge base; its documentation is the READMEs (see
`specs/project.md`).

- `README.md`: front matter keys `names` and `relations` in the documents paragraph; the tool list
  gains `getRelatedKnowledge` and the overview's `type` filter.
- `kb-server/README.md`: the same in the Open Knowledge Format paragraph and the tool table, with a
  short front matter example.
- `kb-server/docs/ARCHITECTURE.md`: "The three knowledge tools" becomes four (new table row,
  `type` on the overview row), a short "Relations" subsection on how the graph is built and
  resolved, `ConceptRelations` and `RelatedKnowledgeTool` in the code map and the MCP wiring
  diagram.
- `examples/sample-knowledge`: front matter of eight documents (table above); `log.md` gets an
  entry if it records such changes.
