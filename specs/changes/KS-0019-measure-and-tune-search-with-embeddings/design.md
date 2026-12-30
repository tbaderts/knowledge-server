# Design — KS-0019: Measure and tune search with embeddings

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- `RetrievalEvalTest` builds an index through `IndexTestSupport` with embeddings disabled, runs the
  golden queries with 20 results, and compares document-level recall@5 and MRR with the floors.
- `KnowledgeIndexService.rebuild` indexes every document that is not `index.md` or `log.md`, and sends
  `SectionChunk::text` of each chunk to `EmbeddingService.embedDocuments`. A chunk whose embedding
  failed stays keyword-only; this is logged but not visible in `IndexStats`.
- `SectionChunker` gives each chunk a breadcrumb (`page.md > Heading > Subheading`), which keyword search
  uses as the title field. The embedded text has only the chunk's own heading. The metadata chunk of a
  page holds title, description and tags.
- `KnowledgeBaseTools.searchKnowledgeBase` works out the pages of a `relatedTo` scope itself.
- `RepositoryProperties.Repo` has `name` and `path`; Docker Compose fills them from `KB_REPO_*`.

Closest examples: `EmbeddingProviderOpenRouterTest` (application context with a stub provider),
`ComposeEmbeddingSettingsTest` (compose settings), `RelationProperties` (a list from the environment).

## Approach

**1. Eval.** The measuring code moves from `RetrievalEvalTest` to a test helper, `RetrievalEval`, so that
it can be tested itself:

- `GoldenSet.load(...)` reads `queries` and the new `everyday` list. A query may have `relatedTo` (path,
  id or name) and `relatedDepth` (default 1).
- `run(index, relations, golden)` returns a figure (queries, recall@5, MRR, misses) per set and mode.
  Without vectors only the keyword mode runs. The metric itself is unchanged.
- Without `-Pkb.eval.embeddings`, the index is built as today. With `-Pkb.eval.embeddings=openrouter` or
  `ollama` (and optionally `-Pkb.eval.embeddings.model`), the test starts the application without a web
  server, with the evaluated repository and that provider, and takes the index from it. So the eval uses
  the server's own wiring and defaults. The key comes from the environment as for the server. Vectors are
  cached in `kb-server/build/eval-index`.
- The run fails when not every chunk has a vector, or when a semantic or hybrid search returns no hit
  with a vector rank (the query was not embedded).
- The floors apply to keyword search on the `queries` set. Before, they were applied to hybrid search
  without vectors, which gives the same ranking.

**2. Folders left out of search.** `Repo` gets a third property, `search-exclude`, a list of folders
relative to the repository. `RepositoryProperties` checks it; `KnowledgeRepository` carries it;
`DocumentRepository.searched(Path)` tells whether a document is searched, comparing whole path segments
(`story` does not exclude `storyboards`). `rebuild` drops the others before they are read. A configured
folder that does not exist gives a warning at startup.

**3. Experiment (a).** `SectionChunk.embeddingText()` returns the page title, the heading path and the
text; `rebuild` sends it in place of `text`. Titles already in the text's own first line are not
repeated. The metadata chunk stays as it is, since it starts with the title. Stored text, excerpts and
keyword fields do not change.

**4. Experiment (b).** `SectionChunker.metadataText` adds a line `Names: …` and a line `Id: …`.

**Order of work.** Eval and folder setting first. Then the everyday set for the oms repository (about 30
queries) is written, kept in this ticket's folder and not changed any more. Then the baseline, (a), and
(b) on top of the result of (a) are measured in that order, with `storyboards` left out in all runs.
After each measurement the rule of the proposal decides; a rejected experiment is removed with its tests.

## Contract Changes

MCP and REST: none.

Configuration, additive:

```yaml
knowledge:
  repositories:
    - name: handbook
      path: ../handbook
      search-exclude: [drafts, archive/old]   # optional; folders search leaves out
```

Environment: `KNOWLEDGE_REPOSITORIES_0_SEARCHEXCLUDE=drafts,archive/old`. Docker Compose:
`KB_REPO_SEARCH_EXCLUDE` and `KB_REPO2_SEARCH_EXCLUDE`, empty by default.

Golden file, additive:

```yaml
everyday:                     # optional; reported separately, no floors
  - query: "what does it cost to keep a book too long"
    expected: [sample/concepts/late-fees.md]
queries:
  - query: "what happens when a hold runs out"
    relatedTo: reservations   # optional; as in searchKnowledgeBase
    expected: [sample/concepts/reservations.md]
```

## Data & Persistence

The embedding cache is keyed by the text that is embedded. If (a) stays, every section gets a new key and
is embedded once more at the next start. The old entries are handled as for any changed page.

## Events & Messaging

None — the server has no messaging.

## Domain, State & Orchestration

- `search-exclude`: blank entries are ignored; `./`, a trailing `/` and backslashes are normalised. An
  absolute path, a path with `..`, or the repository root itself stops the start with a message that
  names the property and the repository.
- A page left out of search is still listed, read, linked and related. As the target of `relatedTo` it
  defines the scope but is not a result itself.
- `ConceptRelations.scope(path, depth)` returns the page and its related pages. The MCP tool and the
  eval both use it; the tool's behaviour does not change.
- `IndexStats` gets `embeddedChunks`, the number of chunks with a vector. The startup log line shows it.

## Alternatives & Decisions

- **Decision: the eval starts the application for a provider run** — rejected: building the provider
  clients in the test, which would copy the wiring and could measure something else than the server does.
- **Decision: folders in the server's configuration** — rejected: a file in the repository (a new format
  that every repository would have to learn), and a front matter key per page (it has to be repeated on
  every page, and pages outside the bundle have no front matter).
- **Decision: folder names only** — rejected: glob patterns; no known need.
- **Decision: left-out pages stay readable** — hiding them would break links to them. Confinement (P-02)
  is a separate matter and is not touched.
- **Decision: no switch for the experiments** — an experiment stays as the only behaviour or goes. The
  README's principle is that search has no knobs.
- **Decision: the heading path in the embedded text, not in the stored text** — otherwise excerpts and
  line numbers would no longer match the file.
- No new dependency.
- Changed during implementation: the eval also takes `-Pkb.eval.search-exclude` (folders, as in the server
  setting), because the measurements must leave `storyboards` out and the eval's repository setting
  replaces the server's.
- Added during verification, from the reviews: a page also counts as left out when a symbolic link leads
  into or from a left-out folder (real paths are compared). Of nested repositories, the one that names the
  document decides. A `search-exclude` without a name and path stops the start, because it would
  otherwise replace the configured repositories with none.

## Risks & Mitigations

- **Fitting to the test queries.** The rule and the everyday set are fixed before the first measurement,
  and every run is recorded, the rejected ones too.
- **About 30 queries are few.** One query that moves from rank 2 to 1 changes MRR by 0.017, so a gain of
  0.02 is close to noise. The per-query changes are recorded next to the figures, so that a gain that
  rests on one query is visible.
- **The provider's answers can vary.** Vectors of unchanged texts come from the cache; the baseline is
  measured in the same session.
- **Cost and privacy.** Only the configured provider with `data-collection: deny` is used; about 1,500
  sections per changed text form. The key is read from the environment and never logged.
- **A normal test run must not call a provider.** The provider is used only with the `-P` property;
  `OPENROUTER_API_KEY` alone does not switch it on.

## Test Strategy

| AC | Level (unit / integration) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | eval | `index/RetrievalEvalTest#recallAt5AndMrrMeetBaseline`, `index/RetrievalEvalReportTest#withoutVectorsOnlyKeywordSearchIsMeasured` (new) | Floors on keyword figures; the report names the modes that were not measured; the index has no vectors |
| AC-2 | integration, stub provider | `index/RetrievalEvalReportTest#withAProviderEveryModeIsMeasured`, `#aMissingVectorFailsTheRun`, `#anUnembeddedQueryFailsTheRun` (new) | Three figures; failure with a message |
| AC-3 | unit | `index/RetrievalEvalReportTest#everydayQueriesAreReportedSeparately` (new) | Own figures; floors pass although every everyday query misses |
| AC-4 | unit | `index/RetrievalEvalReportTest#relatedToLimitsTheResults`, `#anUnknownRelatedToFailsTheRun`, `#anAmbiguousRelatedToFailsTheRun` (new); `docs/ConceptRelationsTest#scope…` (new); existing `relatedTo` tests of the MCP tool | Only pages in scope; failure names the query |
| AC-5 | unit | `index/SearchExcludeTest#aLeftOutFolderIsNotSearched`, `#itsPagesStayReadable` (new) | No hit in any mode; the provider stub never sees the text; list, read and link check work |
| AC-6 | unit and context | `docs/RepositoryPropertiesTest` (new: valid, normalised and invalid values, binding from the environment), `ComposeRepositorySettingsTest` (new: compose passes the setting) | Values and the error message |
| AC-7 | unit | `index/SectionEmbeddingTextTest` (new) if (a) stays; else `index/KnowledgeIndexServiceTest#theEmbeddedTextIsTheSectionText` (new) | The texts the provider stub receives; the excerpt |
| AC-8 | unit | `index/SectionChunkerTest#metadataHasNamesAndId` (new) if (b) stays; else `#metadataHasTitleDescriptionAndTags` | The metadata text, and a search for a name |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Folder names are configuration. The oms queries stay in this ticket's folder under `specs/`; tests use the sample library |
| P-02 | Knowledge repositories are read-only and confined | comply | Path resolution is untouched; `search-exclude` cannot point outside the repository |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | No change |
| P-04 | Retrieval changes are measured | comply | This ticket extends the eval; every variant is recorded; the sample floors are not lowered |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | See the table; AC-7 and AC-8 have a test for either outcome |
| P-06 | Simplicity and dependencies | comply | One setting, no search knobs, no dependency; rejected experiments are removed |
| P-07 | Observability and errors | comply | SLF4J; the start fails with a readable message; the log shows how many chunks have vectors |
| P-08 | Documentation follows behaviour | comply | See below |

## Knowledge Base Updates

- `kb-server/README.md`: indexing (left-out folders; the embedded text and metadata if an experiment
  stays), configuration, retrieval eval (modes, everyday set, `relatedTo`, provider run).
- `README.md`: configuration table (`KB_REPO_SEARCH_EXCLUDE`) and the eval paragraph.
- `.env.example`: the two new variables.
