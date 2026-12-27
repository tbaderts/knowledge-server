# Design — KS-0004: Read configured front matter keys as relations

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- `kb-server/src/main/java/io/kbserver/docs/ConceptRelations.java` (KS-0001) builds the relation
  graph in `build()`: for every concept document it parses the front matter, creates the `Entity`
  and, when the `relations` key holds a mapping, keeps that mapping. In a second pass each entry
  (relation name → one text or a list) is resolved with `resolveTarget` (path, id, name). A
  relation to the document itself is dropped, a repeated (name, target) pair is listed once, an
  unresolved target is kept with its text. `texts(value)` already accepts one value or a list and
  skips mappings, nested lists and blanks.
- Everything else reads this graph: `RelatedKnowledgeTool`, `KnowledgeBaseTools`
  (`readKnowledgeBase` relations block, `searchKnowledgeBase(relatedTo)`), `KnowledgeApiController`
  (`/documents/relations`). None of them needs to change.
- Configuration: `RepositoryProperties` is a record bound with `@ConfigurationProperties("knowledge")`
  and cleaned in its compact constructor; `KnowledgeIndexProperties` binds `knowledge.index`.
  `KbServerApplication` has `@ConfigurationPropertiesScan`. `docker-compose.yml` passes `KB_*`
  variables from `.env` into `KNOWLEDGE_*` environment entries.
- `ConceptRelations` is a `@Component` with one constructor `(DocumentRepository)`, called that way
  by seven tests.

## Approach

1. **`RelationProperties`** (new, `io.kbserver.docs`): record `(List<String> keys)` bound to
   `knowledge.relations`. Its compact constructor strips each entry, drops blanks, drops the
   reserved keys `relations` and `names` (compared ignoring case), removes duplicates and keeps the
   order. `null` means an empty list. Static `none()` for tests.
2. **`ConceptRelations`** gets a second constructor `(DocumentRepository, RelationProperties)`,
   marked `@Autowired`; the existing one-argument constructor stays and delegates with `none()`.
3. **`build()`**: per document the declarations become a list of (relation name, value) pairs
   instead of the raw mapping: first the entries of the `relations` mapping (as today), then, for
   each configured key that is present in the front matter (exact, case-sensitive key match, as
   YAML keys are), the pair (key, value). The second pass iterates the pairs; the existing
   self-relation, duplicate and unresolved handling applies unchanged. So `capability: "/cap.md"`
   plus `relations: {capability: [cap.md]}` gives one relation (AC-4), and a mapping value gives
   none (AC-5).
4. The info log line of the graph build adds the number of configured keys.
5. **Compose:** `KNOWLEDGE_RELATIONS_KEYS: ${KB_RELATION_KEYS:-}` in `docker-compose.yml`, the
   variable (commented) in `.env.example`, a commented example in `application.yml`.

## Contract Changes

No tool signature, REST shape or resource URI changes. New optional configuration:

```yaml
knowledge:
  relations:
    keys: [capability, actors]     # default: none
```

Environment form `KNOWLEDGE_RELATIONS_KEYS=capability,actors`; Docker Compose `KB_RELATION_KEYS`.
Compatible: with the default, outputs are identical to before.

## Data & Persistence

None — the graph is built in memory from front matter; nothing is stored or migrated.

## Events & Messaging

None — no events or messages in this system.

## Domain, State & Orchestration

No state. Validation: the configuration never fails startup; unusable entries are dropped
(AC-7). A configured key with an unusable value in a document is skipped for that document.

## Alternatives & Decisions

- **Configured keys in the server** rather than copying the facts into `relations` blocks in the
  repository: decided by the requester (ticket Goal).
- **A plain list of keys; the relation name is the key.** Alternative: a map key → relation name.
  Rejected for now (proposal, out of scope); a later `key=name` entry form stays compatible with
  a list of strings.
- **One global list**, not per repository (proposal).
- **Explicit `relations` first, configured keys after.** Order only affects the order of listing;
  duplicates are removed either way.
- **Reserved keys dropped silently (debug log) rather than failing startup.** `relations` as a
  configured key would turn the mapping into nonsense; `names` are not references. A wrong
  setting should not stop a server that otherwise works (AC-7).
- **Keep the one-argument constructor** so existing tests stay untouched; `@Autowired` selects the
  two-argument one for Spring.
- **No new dependency**, no build change.
- **Changed after the independent review.** (1) AC-3 gets an exact test:
  `RelationKeysTest#sampleAnswersAreUnchangedWithoutConfiguration` compares six answers for the
  sample repository with texts under `src/test/resources/relation-keys-baseline/`, recorded by
  running the test against `ConceptRelations` as committed before this ticket. The tests named
  for this in the first version of the table did not assert it. (2) A second context test binds an
  empty value, the one Docker Compose passes when the variable is unset. (3) AC-6 is asserted
  over HTTP. (4) Dropped reserved entries are logged at debug, as this design said.
  (5) `KB_RELATION_KEYS` also appears in the README's `.env` example.

## Risks & Mitigations

- **A key that holds free text (e.g. `tags`)** yields many unresolved relations. Documented; the
  operator chooses the keys. No effect unless configured.
- **Binding of an empty environment value** (`KB_RELATION_KEYS` unset → `""`): the constructor
  drops blanks; covered by the context test's blank entry and a unit test.
- **Behaviour without configuration must not move:** the existing characterisation tests of
  KS-0001/KS-0002 (`KnowledgeBaseToolsTest$Unchanged`, `RelatedKnowledgeToolTest`,
  `KbServerApplicationTests`) run unchanged against the sample repository.

## Test Strategy

New test class `kb-server/src/test/java/io/kbserver/kb/RelationKeysTest.java` builds a repository
of invented documents and the real tools and controller with `RelationProperties(["capability",
"actors"])`. New `RelationKeysContextTest` (Spring context) with the fixture repository
`kb-server/src/test/resources/relation-keys/`.

| AC | Level (unit / web-mvc / integration / e2e) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | integration (tools) | `RelationKeysTest#aConfiguredKeyIsARelation` | `getRelatedKnowledge(A)` lists cap.md under `capability`; for cap.md, A is incoming under `capability` |
| AC-2 | integration | `RelationKeysTest#aListValueGivesOneRelationPerTarget` | two `actors` relations, one resolved by path, one by id |
| AC-3 | integration | `RelationKeysTest#withoutConfigurationTheKeysAreNotRelations`; `RelationKeysTest#sampleAnswersAreUnchangedWithoutConfiguration`; `RelationKeysUnsetContextTest#anEmptyValueMeansNoKeys` | same documents, no keys: no `capability`/`actors` relations; six sample answers equal to the recorded baseline |
| AC-4 | unit | `docs/ConceptRelationsTest#configuredKeysMergeWithDeclaredRelations` | `capability → cap` once, `uses → other` kept |
| AC-5 | unit + integration | `ConceptRelationsTest#configuredKeyWithUnusableValueIsSkippedAndUnresolvedIsKept`; `RelationKeysTest#unresolvedAndUnusableValuesGiveNoError` | unresolved relation with text `nowhere`; mapping value gives no relation; tool answer has no `Error:` |
| AC-6 | integration | `RelationKeysTest#scopedSearchAndRestSeeTheRelation` | scope of `relatedTo=cap.md` includes A and A is cited; `/documents/relations?path=A` lists it |
| AC-7 | integration (Spring context) + unit | `RelationKeysContextTest#configuredKeysAreInEffect`; `docs/RelationPropertiesTest#blankAndReservedEntriesAreDropped` | context starts with `capability,actors, ,relations,Names`; bean has `[capability, actors]`; the fixture's relations are served |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Key names come from configuration only; no default keys in code; tests and fixture use invented documents |
| P-02 | Knowledge repositories are read-only and confined | comply | Same reading of front matter as today; targets resolve against known documents only |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | No signature or shape change; outputs differ only when the new property is set |
| P-04 | Retrieval changes are measured | n/a | Search, ranking, chunking and indexing are not touched; a `relatedTo` scope can only grow when keys are configured, and the eval uses no such configuration |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Test per AC above, written before the code |
| P-06 | Simplicity and dependencies | comply | One small record, one constructor, a few lines in `build()`; no dependency |
| P-07 | Observability and errors | comply | Build log line names the number of configured keys; dropped entries at debug; nothing new can throw to a client |
| P-08 | Documentation follows behaviour | comply | READMEs, ARCHITECTURE.md, `.env.example`, `application.yml` comment |

## Knowledge Base Updates

- `README.md`: `KB_RELATION_KEYS` in the Docker Compose section and a sentence in the relations
  section.
- `kb-server/README.md`: the property next to the front matter description.
- `kb-server/docs/ARCHITECTURE.md`: a bullet in the relations section.
- `.env.example`, `kb-server/src/main/resources/application.yml`: commented example.
