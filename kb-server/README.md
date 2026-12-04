# kb-server

A **Model Context Protocol (MCP)** server, built with Spring Boot and Spring AI, that makes one or
more knowledge repositories (folders of markdown) available to coding agents (Claude Code, GitHub
Copilot, Claude Desktop, Cursor), plus a REST API for the [kb-explorer](../kb-explorer) web UI.

How it works in depth: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

## What it provides

**Hybrid search, embedded, no external services required**
- **BM25 keyword search** via embedded Apache Lucene (tokenization, stemming, IDF weighting).
- **Semantic vector search** via local Ollama embeddings + Lucene HNSW. Optional: without Ollama,
  search runs BM25-only.
- **Reciprocal Rank Fusion** combines both rankings, with no weights to tune.
- **Section-granular indexing**: chunks follow the markdown structure, and every hit carries a
  stable citation (`repository/path#anchor`, line range).

**Several named knowledge repositories**
- Each repository has a name and a directory. The name is the prefix of every document path it
  serves, so hits, citations and resources always say where they come from.
- Search can be limited to one repository. A repository whose directory is missing is reported as
  unavailable and the others are still served.

**Four MCP tools**

| Tool | Purpose |
|---|---|
| `getKnowledgeBaseOverview(repository?, category?, detailed?, type?)` | Orientation, once per session. Compact by default: each repository's categories, then one line per concept with title, path, type, status and trust tier. `detailed=true` adds tags, staleness, description and section anchors; on a large knowledge base, combine it with a filter. `type` lists the documents of one type only. |
| `searchKnowledgeBase(query, topK?, category?, status?, type?, tag?, repository?, relatedTo?, relatedDepth?)` | One search entry point. Hybrid by default; each hit shows its repository, type, status and trust. `relatedTo` (a path, an `id` or a name) limits the search to that document and the documents related to it, in both directions; `relatedDepth` (1 to 3) widens that. |
| `readKnowledgeBase(path, anchor?, offset?, limit?)` | Read one cited section, or a whole document with metadata, outline, outgoing links, "cited by" and its typed relations. |
| `getRelatedKnowledge(entity, relation?, direction?, type?, depth?)` | The documents related to one document through the relations declared in front matter, outgoing and incoming. `entity` is a path, an `id` or a name. Filters: one relation name, one direction, the type of the related documents. `depth` (1 to 3) follows the relations further. |

**Open Knowledge Format.** Documents may carry [OKF](https://github.com/GoogleCloudPlatform/open-knowledge-format)
YAML front matter (type, title, description, tags, status, version, `verified`, `stale_after`,
`aliases`). The server parses it for filters, trust tiers, staleness and moved-document lookup.
Documents without front matter are served too. `index.md` and `log.md` are navigation: readable,
not searched.

**Relations.** Two more optional front matter keys connect documents:

```yaml
id: loan-lifecycle
names: [Loans, Borrowing]            # other names of the same thing
relations:                           # relation name -> one target or a list
  dependsOn: [catalogue, membership] # a target is a path, an id or a name
```

- Relation names and types are free text. The server gives none of them a meaning, and it does not
  validate them; check your own vocabulary in the knowledge repository's CI if you want one.
- A target is tried as a path (`<repository>/<path>`, `/<path from the repository root>` or
  relative to the document), then as an `id`, then as a name. Ids and names ignore case. When an id
  or name exists in several repositories, the declaring document's own repository wins.
- A target that matches no document is listed as unresolved; it is never an error.
- **Existing keys as relations.** `knowledge.relations.keys` (environment
  `KNOWLEDGE_RELATIONS_KEYS=partOf,owner`) names front matter keys to read as relations. For a
  document with `partOf: /concepts/catalogue.md` the relation is `partOf`, and its value (one
  text or a list) gives the targets, resolved as above. Keys are matched exactly as written; `relations` and `names`, in any case, cannot be configured.
  A `relations` block still counts; the same relation from both is listed once. The list applies
  to all repositories and is empty by default. Choose keys that hold references: a key with free
  text only produces unresolved targets.
- `getRelatedKnowledge("Loans")` lists what the loan lifecycle depends on and what depends on,
  explains or decides it. `getKnowledgeBaseOverview(type="Guide")` lists all guides.
- `searchKnowledgeBase("grace period", relatedTo="Loans")` searches only the loan lifecycle and the
  documents related to it, and says how many documents that was. An unknown `relatedTo` returns no
  results and says so; it never falls back to searching everything.
- MCP clients that cache the tool list need a reconnect to see `getRelatedKnowledge`.

**MCP resources and prompts**
- Every document is an MCP **resource** (`kb://<repository>/<path>`).
- **Prompts** for spec-driven work: `implement-from-spec`, `validate-against-spec`.

## Prerequisites

- **Java 25** (the Gradle toolchain resolves it)
- **Ollama** (optional, for semantic search): install from https://ollama.com, then
  `ollama pull mxbai-embed-large`

## Quick start

```bash
# Linux/macOS
./run-server.sh
# Windows
.\run-server.ps1
```

This builds the jar and starts the server over **stdio**, serving the bundled sample repository.
To serve your own repositories, set them in `src/main/resources/application.yml` or with
environment variables:

```bash
KNOWLEDGE_REPOSITORIES_0_NAME=handbook KNOWLEDGE_REPOSITORIES_0_PATH=/path/to/handbook ./run-server.sh
```

To run it as a long-lived HTTP server (MCP at `http://localhost:8091/mcp`, REST at `/api/kb`), use
the `local` profile: `./gradlew bootRun --args='--spring.profiles.active=local'`, or Docker Compose
from the repository root. The REST API serves kb-explorer: document list, content, sections,
links, and `GET /api/kb/documents/relations?path=` for a document's names and typed relations (see
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)).

### Register it with an MCP client

**Claude Code** (`.mcp.json`), HTTP:
```json
{ "mcpServers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

**Claude Code / Claude Desktop**, stdio (the client starts the server):
```json
{ "mcpServers": { "knowledge": { "command": "/path/to/knowledge-server/kb-server/run-server.sh" } } }
```

**VS Code / Copilot** (`.vscode/mcp.json`):
```json
{ "servers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

## Configuration

```yaml
knowledge:
  repositories:
    - name: handbook              # lowercase, unique: [a-z0-9][a-z0-9._-]*
      path: ../handbook           # absolute, or relative to the working directory
  index:
    cache-dir: .kb-index          # persistent embedding cache
    embeddings:
      enabled: true               # false = BM25-only, no Ollama needed
```

The full list, including chunking and embedding-model settings, is in
[docs/ARCHITECTURE.md §6](docs/ARCHITECTURE.md#6-configuration--operations).

| Profile | Purpose |
|---|---|
| _(default)_ | MCP server over stdio, no web server |
| `local` | MCP over HTTP and the REST API on :8091, with debug logging |
| `dev` | MCP over HTTP and the REST API on :8091 (used by Docker Compose) |

OTLP export of traces, metrics and logs is off unless `OTLP_EXPORT_ENABLED=true`
(endpoint `OTLP_ENDPOINT`, default `http://localhost:4318`).

## Testing and retrieval evaluation

```bash
./gradlew check
```

The suite includes a **retrieval eval** (`RetrievalEvalTest`): golden queries against the sample
repository, computing document-level recall@5 and MRR for BM25-only retrieval (no Ollama needed).
The build fails if either drops below its floor. To evaluate your own repository with your own
golden set:

```bash
./gradlew test --tests '*RetrievalEvalTest' \
  -Pkb.eval.repository=<name>=<directory> -Pkb.eval.golden=<golden-queries.yaml>
```

## Development

Add a tool: annotate a method with `@Tool` in a `@Component` and register the class in
`McpToolsConfig`. Parameter names are preserved via the `-parameters` compiler flag.

Packages: `io.kbserver.index` (Lucene index, chunker, embeddings, RRF), `io.kbserver.kb` (MCP tools,
resources, prompts), `io.kbserver.docs` (repositories, document I/O, markdown, front matter, links, relations),
`io.kbserver.api` (REST API for kb-explorer).
