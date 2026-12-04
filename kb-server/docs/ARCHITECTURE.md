# kb-server — Architecture

**How the server works, and how a coding agent uses it.**

> This document describes the *implemented* system: what the server is, how agents use it, how
> retrieval works inside, and how it is configured.

---

## 1. What this server is

`kb-server` is a [Model Context Protocol](https://modelcontextprotocol.io) server that makes one or
more **knowledge repositories** (folders of markdown: specifications, concepts, decisions, guides)
addressable by coding agents (Claude Code, GitHub Copilot agent mode, Claude Desktop, Cursor). It
also serves a REST API that the `kb-explorer` web UI reads.

It is a **thin adapter**, not a knowledge store of its own:

- The source of truth stays in the markdown files on disk.
- The server adds a fast, citable retrieval layer and exposes it over MCP and REST.

Everything runs **in one JVM process with no external services required**: the search index is
embedded (Apache Lucene), keyword search always works, and semantic search joins in automatically
when a local Ollama is present.

### Technology

| | |
|---|---|
| Runtime | Java 25, Spring Boot 4.1, Spring AI 2.0 |
| MCP | `spring-ai-starter-mcp-server-webflux`: stdio, or streamable HTTP at `/mcp` |
| Search | Apache Lucene 10 (BM25 + HNSW vectors), in-memory index |
| Embeddings | Ollama (local), default `mxbai-embed-large` (1024-dim) — optional |
| Build | Gradle |

---

## 2. The big picture

```mermaid
flowchart TB
    Agent["🤖 Coding agent<br/>(Claude Code · Copilot · Claude Desktop · Cursor)"]
    UI["🖥️ kb-explorer<br/>(React)"]

    subgraph Server["kb-server (single JVM)"]
        direction TB
        MCP["MCP layer (Spring AI)<br/>tools · resources · prompts"]
        API["KnowledgeApiController<br/>/api/kb"]
        KBT["KnowledgeBaseTools · RelatedKnowledgeTool<br/>search · read · overview · related"]
        Index["KnowledgeIndexService<br/>Lucene BM25 + HNSW + RRF"]
        Embed["EmbeddingService<br/>prefixes + content-hash cache"]
        Repo["DocumentRepository<br/>+ MarkdownParser / Chunker"]
        MCP --> KBT --> Index
        API --> Index
        API --> Repo
        Index --> Repo
        Index --> Embed
    end

    KB1["📄 repository A/*.md"]
    KB2["📄 repository B/*.md"]
    Ollama["🧠 Ollama :11434<br/>(optional, local)"]

    Agent ==>|MCP stdio or HTTP| MCP
    UI ==>|HTTP| API
    Repo ==>|reads & indexes| KB1
    Repo ==>|reads & indexes| KB2
    Embed -.->|embeds via| Ollama
```

Three things cross the process boundary:

1. **Clients ↔ server.** Agents speak MCP, either over stdio (the agent spawns the server as a
   subprocess) or over HTTP (a long-running server, e.g. under Docker Compose). The UI uses REST.
2. **Server ↔ knowledge repositories** is plain file I/O at startup (and on demand).
3. **Server ↔ Ollama** is an optional outbound call; the server is useful without it.

### Knowledge repositories

The server serves any number of named repositories (`knowledge.repositories`, see §6). Every
document path starts with its repository's name: `handbook/concepts/onboarding.md` lives at
`concepts/onboarding.md` under the `handbook` repository's directory. So citations, links, aliases
and `kb://` resources from different repositories never collide, and every search hit says where
it came from. A repository whose directory does not exist is reported as unavailable; the others
are still served.

---

## 3. How an agent actually uses it

Frontier coding agents are *agentic searchers*: they do not fire one query and accept five chunks.
They iterate the same loop they use on source code (*glob → grep → read*), here re-shaped for
documentation:

```
orient ──► search ──► read the cited section ──► cite & act ──► (repeat)
```

```mermaid
sequenceDiagram
    participant A as Coding agent
    participant S as kb-server
    participant I as Lucene index

    Note over A,S: Once per session
    A->>S: getKnowledgeBaseOverview()
    S-->>A: Repositories and categories, then one line per doc: title, path, type, status

    Note over A,S: Per question
    A->>S: searchKnowledgeBase("how are refunds approved")
    S->>I: BM25 + vector retrieval, RRF fusion
    I-->>S: ranked section hits
    S-->>A: markdown hits: [repository] repository/path#anchor (lines, status, excerpt)

    A->>S: readKnowledgeBase(path, anchor)
    S-->>A: full section text + line range

    Note over A: Implements / validates code, citing path#anchor
```

The contract that makes the loop tight is the **citation**. Every search hit carries a stable
`repository/path#anchor` (plus a heading breadcrumb and source line range). That citation is a live
link:

- the agent can **quote it authoritatively** in code comments, PR descriptions and review notes, and
- the *same* `path#anchor` is the argument to `readKnowledgeBase`, so any hit is exactly one call
  away from its full context.

This is why the server returns **section hits with citations**, not anonymous token-window chunks:
a chunk with no address is a dead end; a cited section is a navigable node.

### The knowledge tools

| Tool | When the agent calls it | Returns |
|---|---|---|
| `getKnowledgeBaseOverview(repository?, category?, detailed?, type?)` | Once, at the start of a session, for orientation; again with a filter and `detailed=true` to look closer at one area. | Index stats and the repositories (unavailable ones marked). By default it is compact: each repository's categories with counts, then one line per document, grouped by folder, with title, path, type/status/trust and a STALE marker. `detailed=true` adds tags, version, a one-line summary and the H2 section anchors. Filters: `repository`, `category` (top-level folder) and `type` (document type). An unknown repository, category or type gives a short answer that lists the known ones. The compact default keeps a knowledge base of a few hundred documents within MCP clients' tool-output limits. |
| `searchKnowledgeBase(query, topK?, category?, status?, type?, tag?, repository?, relatedTo?, relatedDepth?)` | For any "where do the docs say…" question; with `relatedTo`, for "what do the documents around X say about…". | Markdown list of the top section hits, each labelled `[repository]` with its `path#anchor` citation, breadcrumb, line range, facets and a ~400-char excerpt. Hybrid by default; states its mode and how many further matches exist. An unknown repository gives an empty result that lists the known ones. `relatedTo` (a path, an `id` or a name) limits the search to that document and the documents related to it; the answer then states the scope. An unknown or ambiguous `relatedTo` gives no results and says why. |
| `readKnowledgeBase(path, anchor?, offset?, limit?)` | To read a cited section (or a whole doc) in full before relying on it. | The exact section text with its line range, **or** the whole document with its metadata, repository, names, links, typed relations and section outline; `offset`/`limit` paginate long docs by character. |
| `getRelatedKnowledge(entity, relation?, direction?, type?, depth?)` | For "what does this depend on", "what applies to this", "which guides cover this": questions that follow a relationship instead of matching text. | The documents related to `entity` (a path, a front matter `id` or a name), grouped by direction (outgoing, incoming) and relation name, each with its path, title, type and status. `depth` (default 1, maximum 3) follows the relations further and states the distance. Unresolved targets are listed as such. An unknown entity is a tool error; a name shared by several documents lists the candidates. |

Design choices that matter for agents:

- **No retrieval knobs.** There is deliberately no `keywordWeight`, `semanticWeight`, or
  `similarityThreshold`. Agents should ask questions, not tune a search engine; the server picks the
  strategy.
- **Markdown, not JSON.** Tools return strings rendered as markdown: models parse a compact cited
  list more reliably than nested records, and it renders well in client UIs.
- **In-band next-action hints.** Search responses end with *"To read any result in full:
  `readKnowledgeBase(path, anchor)`"*; empty results suggest reformulations and point at
  `getKnowledgeBaseOverview()`.
- **Honest mode reporting.** Each search says whether it ran *hybrid* or *BM25-only*, so the agent
  (and the human reading the trace) knows what produced the ranking.

### Relations between documents

Search finds text that resembles a question. It cannot follow a relationship. For that, documents
declare typed relations in their front matter, and `ConceptRelations` holds them as a graph:

```yaml
id: loan-lifecycle
names: [Loans, Borrowing]
relations:
  dependsOn: [catalogue, membership]
```

- **The documents stay the source of truth.** The graph is built in memory from the front matter,
  on first use after each index build. There is no graph store and nothing is written.
- **The vocabulary belongs to the repositories.** Relation names and document types are free text;
  the server interprets none of them and derives no inverse or transitive relations.
- **A target is a path, an `id` or a name.** Paths are tried first (`<repository>/<path>`,
  `/<path from the repository root>`, or relative to the declaring document), then ids, then
  `names`; ids and names ignore case. If an id or name exists in several repositories, the
  declaring document's own repository wins; if it is still ambiguous, the target stays unresolved.
  Targets are matched against the known documents only, so a target cannot reach outside the
  repositories.
- **Other front matter keys can be read as relations.** `knowledge.relations.keys` lists keys
  (none by default); for a document that has one, the key is the relation name and its value the
  target or targets. They are added after the document's `relations` entries and go through the
  same resolution, so every consumer of the graph sees them. The key names live in configuration
  only: the server knows no repository's vocabulary. Blank entries and the keys `relations` and
  `names` are ignored.
- **Unresolved targets are kept and marked**, like broken links. A `relations` value that is not a
  mapping is ignored and the document is served as usual.
- **Walks go one direction at a time**, breadth first, up to three steps. A document is listed at
  its shortest distance, once per relation name that reaches it there, and the start document is
  never listed, so cycles end.

`aliases` keeps its meaning (former ids of a moved document); `names` are the other names of the
thing a document describes.

**Search within a neighbourhood.** `searchKnowledgeBase(query, relatedTo=…)` resolves the entity
like `getRelatedKnowledge` does, collects its own document and the documents reached over relations
in either direction (up to `relatedDepth` steps, each direction walked on its own), and searches
only those. Relation names are not interpreted and do not affect the ranking.

### Beyond tools: resources and prompts

MCP exposes three capability types; this server uses all three.

- **Resources** — every document is published as `kb://<repository>/<path>`. Clients like Claude
  Code/Desktop let a user **attach a whole document to the conversation** with no tool round-trip.
- **Prompts** — two reusable, parameterised workflows encode spec-driven development so any client
  can discover them:
  - `implement-from-spec(spec, feature)` — read the spec, restate its constraints with citations,
    write tests first, implement traceably, then report spec gaps.
  - `validate-against-spec(file, spec)` — compare code to the governing spec section by section and
    report findings as *severity · location · citation · fix*, including what is already compliant.

---

## 4. Inside the retrieval engine

### 4.1 The unit of retrieval: the section chunk

Documents are split by **markdown structure**, not by a fixed token window (`SectionChunker` +
`MarkdownParser` + `MarkdownAnchors`):

- One chunk per heading, covering the text up to the next heading of any level.
- Each chunk carries everything a citation needs (`SectionChunk`): `path` (with its repository
  prefix), GitHub-style `anchor`, a full `breadcrumb` (`doc > H1 > H2 > …`), the section
  `title`/`level`, 1-based `startLine`/`endLine`, and the document's metadata.
- **Tiny sections** (< `min-section-chars`, default 200) merge into a neighbour, the larger of the
  two keeping the citation identity.
- **Oversized sections** (> `max-section-chars`, default 6000) split at blank lines **outside fenced
  code blocks**; continuation parts keep the section's anchor and get a `[breadcrumb (cont.)]`
  prefix.

The result: keyword search, vector search, and `readKnowledgeBase` all address the *same* unit,
which is exactly what makes fusion and citations coherent.

### 4.2 Indexing (at startup)

`KnowledgeIndexService.rebuild()` runs on `ApplicationReadyEvent`:

1. `DocumentRepository` walks every available repository and reads every doc.
2. `SectionChunker` turns each doc into section chunks.
3. `EmbeddingService` embeds the chunk texts (if embeddings are enabled and Ollama is reachable),
   serving unchanged chunks from a disk cache.
4. Chunks are written to an in-memory Lucene index (`ByteBuffersDirectory`):
   - analysed text fields `body` and `title` (EnglishAnalyzer: tokenization, stemming, stopwords)
     for BM25,
   - a `KnnFloatVectorField` (cosine) when a vector is present,
   - keyword fields for filter push-down: `category`, `status`, `type`, `tag` and `repository`,
   - stored fields (path, anchor, breadcrumb, text, line range) for rendering.
5. The new index is published as an immutable `Snapshot` and the previous one is closed. Rebuild is
   `synchronized` and swaps atomically, so reads never see a half-built index.

### 4.3 Querying (hybrid + RRF)

`searchKnowledgeBase` → `KnowledgeIndexService.search()`:

```
        query
          │
   ┌──────┴───────┐
   ▼              ▼
 BM25          vector (HNSW, cosine)
 body+title    query embedded with the
 title boost   model's query prefix
 ×2            (skipped if embeddings off)
   │              │
   └──────┬───────┘
          ▼
 Reciprocal Rank Fusion   score(d) = Σ 1 / (k + rank_r(d)),  k = 60
          ▼
 de-duplicate by citation (best chunk per section)
          ▼
 sort · take topK          (filters are applied inside both retrievers)
```

Why **Reciprocal Rank Fusion** rather than a weighted score sum: BM25 scores (unbounded) and cosine
similarities (0–1) are not comparable, and any weighting is arbitrary. RRF fuses by **rank**, so
only ordering matters — robust to outliers, nothing to tune. Each retriever contributes
`candidates = max(50, topK×10)` results before fusion, so the fused list has depth to work with.

A `relatedTo` scope is one more filter (the set of document paths) inside both retrievers, so
`topK` is filled with the best sections of the scope even when sections elsewhere would rank
higher; it is not a clean-up after an unrestricted search.

BM25 statistics (IDF) are computed over all repositories together. Use the `repository` filter for
a focused search in one of them.

Defaults: `topK = 5` (max 20), excerpts ≈ 400 chars, title-hit boost ×2.

### 4.4 Embeddings: optional, cached, graceful

`EmbeddingService` wraps the auto-configured Ollama `EmbeddingModel`:

- **Instruction prefixes.** Retrieval-tuned models are trained with distinct query vs. document
  prefixes and underperform without them; the prefixes are configurable per model
  (`knowledge.index.embeddings.query-prefix` / `document-prefix`). The default `mxbai-embed-large`
  uses a query prefix and no document prefix.
- **Content-hash disk cache** (`.kb-index/embedding-cache-<model>.json`). The cache key is
  `SHA-256(model · prefix · text)`, so a restart only embeds new or changed sections, and switching
  models transparently re-embeds.
- **Graceful degradation.** If embeddings are disabled or Ollama is unreachable, indexing and search
  fall back to **BM25-only** automatically for that run — search keeps working, and every response
  reports the `BM25 keyword only` mode.

---

## 5. MCP wiring

```mermaid
flowchart LR
    subgraph SpringAI["Spring AI MCP server starter"]
        TCP["MethodToolCallbackProvider"]
        RES["SyncResourceSpecification[]"]
        PR["SyncPromptSpecification[]"]
    end

    McpToolsConfig -->|tools| TCP
    KbMcpFeaturesConfig -->|resources| RES
    KbMcpFeaturesConfig -->|prompts| PR

    TCP --> ToolMethods["@Tool methods:<br/>searchKnowledgeBase · readKnowledgeBase<br/>getKnowledgeBaseOverview · getRelatedKnowledge · ping"]
```

- Tools are plain methods annotated `@Tool` on Spring `@Component`s, collected by
  `MethodToolCallbackProvider` in `McpToolsConfig`. Parameter names survive compilation (the
  `-parameters` javac flag) so the MCP schema is meaningful.
- Resources and prompts are registered as beans in `KbMcpFeaturesConfig`.
- The contact surface with Spring AI is intentionally small — MCP transport and `@Tool`
  registration only. All retrieval logic is framework-agnostic (Lucene + a thin embedding client).

**Adding a tool:** annotate a method with `@Tool` on a `@Component`, then list that component in
`McpToolsConfig.tools(...)`.

---

## 6. Configuration & operations

All settings live in `src/main/resources/application.yml`:

```yaml
knowledge:
  repositories:                 # name = path prefix; path = directory (absolute or relative)
    - name: handbook
      path: ../handbook
    - name: decisions
      path: /srv/knowledge/adr
  index:
    cache-dir: .kb-index          # embedding cache (gitignored)
    min-section-chars: 200        # merge smaller sections with a neighbour
    max-section-chars: 6000       # split larger sections at paragraph boundaries
    embeddings:
      enabled: true               # false = BM25-only, no Ollama needed
      query-prefix: "Represent this sentence for searching relevant passages: "
      document-prefix: ""
      batch-size: 16

spring:
  ai:
    ollama:
      base-url: http://localhost:11434
      embedding:
        options:
          model: mxbai-embed-large
```

Repository names are lowercase (`[a-z0-9][a-z0-9._-]*`) and unique; a bad or duplicate name fails
startup. The environment form is `KNOWLEDGE_REPOSITORIES_0_NAME` / `KNOWLEDGE_REPOSITORIES_0_PATH`,
then `_1_`, and so on.

**Changing the embedding model** also means setting the matching prefixes:

| Model | query-prefix | document-prefix |
|---|---|---|
| `mxbai-embed-large` (default) | `Represent this sentence for searching relevant passages: ` | _(none)_ |
| `nomic-embed-text` | `search_query: ` | `search_document: ` |
| `bge-m3` | _(none)_ | _(none)_ |
| `snowflake-arctic-embed2` | `query: ` | _(none)_ |

### Run profiles

| Profile | Web server | Purpose |
|---|---|---|
| _(default)_ | none | MCP server over stdio. What agents launch as a subprocess. |
| `local` | reactive (:8091) | MCP over HTTP plus the REST API (`/api/kb/**`) for `kb-explorer`, with debug logging. |
| `dev` | reactive (:8091) | MCP over HTTP plus the REST API, as run by Docker Compose. |

### REST API (`/api/kb`, `local` and `dev` profiles)

| Endpoint | Returns |
|---|---|
| `GET /repositories` | `[{name, available, documentCount}]` (no host paths) |
| `GET /documents?repository=` | Document metadata, optionally of one repository |
| `GET /documents/read?path=` · `/documents/sections?path=` · `/documents/links?path=` | Content, section outline, links and backlinks |
| `GET /documents/relations?path=` | `{names, outgoing: [{relation, target, title, targetText}], incoming: [{relation, source, title}]}`: the document's names, the typed relations it declares and those declared to it, one step. An unresolved target has `target` and `title` null. Empty lists for an unknown path |
| `GET /search/{keyword,semantic,hybrid}?query=&repository=` | Hits, each with its `repository` |
| `GET /health` | Status and document count |

An unknown `repository` is a `400` with an RFC 7807 `application/problem+json` body.

### Operational model & limits

- **Stateless across restarts** except the embedding cache. The index is rebuilt from disk each
  start; nothing else is persisted.
- **The index is a startup snapshot.** Editing a document while the server is running does **not**
  re-index it — there is no file watcher; restart to pick up changes. (`rebuild()` exists and is
  concurrency-safe, but nothing triggers it after startup.)
- **MCP resources are also a startup snapshot**, enumerated once.
- **The link graph and the relation graph follow the index:** each index build drops them, and they
  are rebuilt from the documents on first use.
- **No auth / multi-tenant model.** It is a developer tool; it trusts its local environment and
  should not be exposed publicly.

---

## 7. Quality: measured, not asserted

Retrieval quality is pinned by an **evaluation harness** (`RetrievalEvalTest`, tagged
`@Tag("eval")`): golden queries against a knowledge repository, computing document-level
**recall@5** and **MRR** for BM25-only retrieval (so CI needs no Ollama). The build fails if either
drops below its floor.

By default it runs the golden set in `src/test/resources/retrieval-evals/golden-queries.yaml`
against the bundled sample repository (`../examples/sample-knowledge`). To evaluate your own
repository, keep a golden set next to it and run:

```bash
./gradlew test --tests '*RetrievalEvalTest' \
  -Pkb.eval.repository=<name>=<directory> -Pkb.eval.golden=<golden-queries.yaml>
```

A golden file may set its own floors (`baseline: {recallAt5, mrr}`) and list top-level folders that
need no query (`excludeFolders`).

Any change to retrieval (analyzer, chunking, fusion, embedding model, prefixes) should re-run the
eval and move the floors — up on improvement, never silently down.

---

## 8. Code map

| Package | Responsibility |
|---|---|
| `io.kbserver` | Spring Boot entry point, OTLP log wiring. |
| `io.kbserver.kb` | The knowledge tools (`KnowledgeBaseTools`, `RelatedKnowledgeTool`); tool registration (`McpToolsConfig`); MCP resources + prompts (`KbMcpFeaturesConfig`). |
| `io.kbserver.index` | Lucene index + hybrid search + RRF (`KnowledgeIndexService`), chunking (`SectionChunker`, `SectionChunk`), embeddings (`EmbeddingService`), config (`KnowledgeIndexProperties`). |
| `io.kbserver.docs` | Repositories (`RepositoryProperties`, `KnowledgeRepository`), document discovery & I/O (`DocumentRepository`), markdown parsing (`MarkdownParser`), anchors (`MarkdownAnchors`), front matter, links (`ConceptLinks`) and typed relations (`ConceptRelations`). |
| `io.kbserver.api` | REST API for `kb-explorer` (`local` and `dev` profiles). |
| `io.kbserver.tools` | `HealthTools` (`ping`). |

---

## 9. Design principles in one breath

1. **Agent-facing first.** Few powerful tools, citation-centric results, markdown responses, in-band
   guidance. The retrieval internals serve that, not the reverse.
2. **Embedded and local by default.** No vector DB, no search service to operate; nothing leaves the
   machine unless you configure it to.
3. **Graceful, honest degradation.** Lose Ollama and search keeps working as BM25 and says so; lose
   a repository directory and the others keep being served.
4. **Measured.** No retrieval claim ships without an eval number behind it.
5. **Any knowledge, many repositories.** Nothing in the server knows about a particular domain; the
   repositories it serves are configuration.
