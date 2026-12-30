# kb-server

**An MCP and REST server that gives coding agents cited, section-level search over folders of
markdown.**

kb-server indexes one or more knowledge repositories with hybrid BM25 and semantic search and
serves them to Claude Code, GitHub Copilot, Claude Desktop, Cursor and any other
[Model Context Protocol](https://modelcontextprotocol.io) client. It also serves the REST API that
[kb-explorer](../kb-explorer) reads.

## At a glance

| | |
|---|---|
| HTTP port | `8091` (profiles `local` and `dev`) |
| MCP transports | stdio (default profile) · streamable HTTP at `/mcp` |
| REST API | `/api/kb/**` and `/api/kb/health` (profiles `local` and `dev`) |
| Runtime | Java 25 · Spring Boot 4.1 · Spring AI 2.0 · Apache Lucene 10 |
| Embeddings | Ollama (`mxbai-embed-large`, default) or OpenRouter (`baai/bge-m3`); optional |
| Build | Gradle (`./gradlew check`) |

Contents: [Purpose](#purpose) · [Architecture](#architecture) · [Core features](#core-features) ·
[Run](#run) · [Configuration](#configuration) · [Testing](#testing)

## Purpose

kb-server is a **thin adapter**, not a knowledge store of its own. The source of truth stays in the
markdown files on disk. The server adds a fast, citable retrieval layer and exposes it over MCP and
REST.

Everything runs **in one JVM process with no external services required**. The search index is
embedded (Apache Lucene), keyword search always works, and semantic search joins in when a local
Ollama is reachable or OpenRouter is configured.

The design principles:

1. **Agent-facing first.** Few powerful tools, citation-centric results, markdown responses and
   in-band guidance. The retrieval internals serve that, not the reverse.
2. **Embedded and local by default.** No vector database and no search service to operate. Nothing
   leaves the machine unless you configure it to.
3. **Graceful, honest degradation.** Without embeddings, search keeps working as BM25 and says so.
   Without a repository directory, the other repositories are still served.
4. **Measured.** No retrieval change ships without an eval number behind it.
5. **Any knowledge, many repositories.** Nothing in the server knows about a particular domain. The
   repositories it serves are configuration.

## Architecture

![kb-server packages: MCP tools and the REST API use the index and the document layer, which reads the knowledge repositories](docs/images/kb-server-architecture.svg)

Three things cross the process boundary:

1. **Clients and the server.** Agents speak MCP, either over stdio (the agent starts the server as
   a subprocess) or over HTTP (a long-running server, for example under Docker Compose). kb-explorer
   uses REST.
2. **The server and the knowledge repositories.** Plain, read-only file I/O, at startup and on
   demand.
3. **The server and the embedding provider**, Ollama or OpenRouter. An optional outbound call. The server is useful without it.

### Knowledge repositories

The server serves any number of named repositories (`knowledge.repositories`, see
[Configuration](#configuration)). Every document path starts with its repository's name:
`handbook/concepts/onboarding.md` is `concepts/onboarding.md` under the `handbook` repository's
directory. Citations, links, aliases and `kb://` resources from different repositories therefore
never collide, and every search hit says where it came from. A repository whose directory does not
exist is reported as unavailable, and the others are still served. Paths from requests are resolved
inside a configured repository only.

Only documents are served, that is, files ending in `.md` or `.markdown`. Any other file in the
folder, such as `.env`, `.git/config` or a JSON file, is answered like a missing document. A document
may still link to an image or a data file: the link counts as valid, but the server does not return
the file's content.

A link to a missing file is marked as broken and never stops a read. The same goes for a link whose
percent escapes are malformed, such as `100%.md`: it is listed with its text as written (the correct
link is `100%25.md`). If the links of a document cannot be worked out at all, it is shown without
them and is not named as citing other documents, and a `WARN` line in the log names it.

A symbolic link to a document inside the same repository is served, and the repository folder may be
a link itself. A link that leads outside is ignored, so its target is not listed, indexed or read. A
linked folder is never searched for documents; those behind a folder link that stays inside the
repository can still be read by path. Log level `DEBUG` for `io.kbserver.docs` names each linked file
that is ignored. Hard links cannot be told apart from ordinary files, so do not hard-link private
files into a repository.

### How an agent uses it

Coding agents search iteratively. They run the loop they use on source code (glob, grep, read),
here shaped for documentation:

```
orient ──► search ──► read the cited section ──► cite and act ──► (repeat)
```

The contract that keeps the loop tight is the **citation**. Every search hit carries a stable
`repository/path#anchor`, a heading breadcrumb and the source line range. The agent can quote that
citation in code comments, pull requests and reviews, and the same `path#anchor` is the argument to
`readKnowledgeBase`, so every hit is one call away from its full context. That is why the server
returns section hits with citations rather than anonymous token-window chunks.

Choices that matter for agents:

- **No retrieval knobs.** There is no `keywordWeight`, `semanticWeight` or `similarityThreshold`.
  Agents ask questions; the server picks the strategy.
- **Markdown, not JSON.** Tools return markdown text. Models parse a compact cited list more
  reliably than nested records, and it renders well in client UIs.
- **In-band next steps.** Search answers end with how to read a result in full; empty results
  suggest reformulations and point at `getKnowledgeBaseOverview()`.
- **Honest mode reporting.** Each search says whether it ran hybrid or BM25-only.

### Retrieval engine

**The unit of retrieval is the section.** Documents are split by markdown structure, not by a fixed
token window (`SectionChunker`, `MarkdownParser`, `MarkdownAnchors`):

- One chunk per heading, covering the text up to the next heading of any level.
- Each chunk (`SectionChunk`) carries everything a citation needs: the path with its repository
  prefix, a GitHub-style anchor, the breadcrumb (`doc > H1 > H2 > …`), the section title and level,
  the 1-based start and end lines, and the document's metadata.
- Sections shorter than `min-section-chars` (default 200) merge into a neighbour; the larger of the
  two keeps the citation.
- Sections longer than `max-section-chars` (default 6000) split at blank lines outside fenced code
  blocks. Continuation parts keep the section's anchor and get a `[<breadcrumb> (cont.)]` prefix.

Keyword search, vector search and `readKnowledgeBase` all address the same unit, which keeps fusion
and citations coherent.

**Indexing at startup.** `KnowledgeIndexService.rebuild()` runs on `ApplicationReadyEvent`:

1. `DocumentRepository` walks every available repository. Documents in a folder the repository leaves
   out of search (`search-exclude`) are skipped, the others are read.
2. `SectionChunker` turns each document into section chunks.
3. `EmbeddingService` embeds the chunk texts, as they are in the page, if embeddings are enabled and the provider is reachable,
   serving unchanged chunks from its disk cache.
4. The chunks are written to an in-memory Lucene index (`ByteBuffersDirectory`): analysed `body` and
   `title` fields for BM25 (EnglishAnalyzer), a cosine `KnnFloatVectorField` when a vector is
   present, keyword fields for the filters (`category`, `status`, `type`, `tag`, `repository`) and
   stored fields for rendering.
5. The new index is published as an immutable snapshot and the previous one is closed. Rebuilds are
   synchronized and swap atomically, so a reader never sees a half-built index.

**Querying.** `searchKnowledgeBase` runs two retrievers and fuses their rankings:

![Retrieval pipeline: BM25 and vector search, fused by Reciprocal Rank Fusion, one hit per section, top K](docs/images/retrieval-pipeline.svg)

BM25 scores are unbounded and cosine similarities lie between 0 and 1, so any weighted sum of the
two is arbitrary. Reciprocal Rank Fusion (`score(d) = Σ 1 / (60 + rank)`) fuses by rank instead:
only the ordering matters, and there is nothing to tune. A `relatedTo` scope is one more filter
inside both retrievers, so `topK` is filled with the best sections of the scope rather than cleaned
up after an unrestricted search. BM25 statistics (IDF) are computed over all repositories together;
use the `repository` filter for a focused search in one of them. Excerpts are about 400 characters.

Each retriever contributes its best 200 chunks for any `topK` up to 50, so `topK` says how much of the
ranking is returned and does not change its order: the first 5 of 20 results are the 5 results of
`topK=5`. Longer lists, possible over REST only, draw on four chunks per result: their order can
differ, and with many long sections a list can be shorter than `topK`.

**Embeddings: optional, cached, graceful.** `EmbeddingService` wraps one Spring AI
`EmbeddingModel`. `EmbeddingProviderEnvironment` selects it at startup from
`knowledge.index.embeddings.provider`: Spring AI's Ollama model, or `OpenRouterEmbeddingModel`.

- **Instruction prefixes.** Retrieval-tuned models expect distinct query and document prefixes and
  do worse without them. They are configurable per model (see [Configuration](#configuration)).
- **Content-hash disk cache.** `.kb-index/embedding-cache-<model>.json`, keyed by
  `SHA-256(model · prefix · text)`. A restart embeds only new or changed sections, and switching
  models re-embeds transparently.
- **Limits of a run.** Batches are sent one after the other, and search has no results until the
  first index is built: a first start with some thousand sections can take minutes, later ones use the
  cache. OpenRouter's HTTP 401, 402, 403 and 404 end the embedding of a run at once, and so do three
  batches in a row without a single vector, with either provider; the next start embeds what is missing.
- **Graceful degradation.** If embeddings are disabled, the OpenRouter key is missing or the provider
  is unreachable, indexing and search fall back to BM25-only. Search answers then report the
  `BM25 keyword only` mode. Only when the index has vectors and the provider fails later do they still
  say hybrid; the hits then have no semantic rank.

### MCP wiring

- Tools are methods annotated `@Tool` on Spring `@Component`s, collected by
  `MethodToolCallbackProvider` in `McpToolsConfig`. Parameter names survive compilation (the
  `-parameters` compiler flag), so the MCP schema is meaningful.
- Resources and prompts are registered as beans in `KbMcpFeaturesConfig`.
- The contact surface with Spring AI is small: the MCP transport and `@Tool` registration. The
  retrieval logic is framework-agnostic (Lucene and a thin embedding client).

### Operational model and limits

- **Stateless across restarts** apart from the embedding cache. The index is rebuilt from disk at
  every start.
- **The index is a startup snapshot.** Editing a document while the server runs does not re-index
  it: there is no file watcher, so restart to pick up changes.
- **MCP resources are also a startup snapshot**, listed once.
- **The link and relation graphs follow the index.** Each index build drops them, and they are
  rebuilt from the documents on first use.
- **No authentication.** It is a developer tool that trusts its local environment. Do not expose it
  publicly.

### Code map

| Package | Responsibility |
|---|---|
| `io.kbserver` | Spring Boot entry point (`KbServerApplication`), OTLP log export (`OpenTelemetryLogging`). |
| `io.kbserver.kb` | The knowledge tools (`KnowledgeBaseTools`, `RelatedKnowledgeTool`), tool registration (`McpToolsConfig`), resources and prompts (`KbMcpFeaturesConfig`), plain-text tool results (`PlainTextResultConverter`). |
| `io.kbserver.tools` | `HealthTools` (`ping`). |
| `io.kbserver.index` | Lucene index, hybrid search and RRF (`KnowledgeIndexService`), chunking (`SectionChunker`, `SectionChunk`), embeddings (`EmbeddingService`), settings (`KnowledgeIndexProperties`). |
| `io.kbserver.docs` | Repositories (`RepositoryProperties`, `KnowledgeRepository`), document discovery and I/O (`DocumentRepository`, `DocumentFileUtils`), markdown (`MarkdownParser`, `MarkdownAnchors`), front matter (`FrontMatter`, `OkfMetadata`), links (`ConceptLinks`) and relations (`ConceptRelations`, `RelationProperties`). |
| `io.kbserver.api` | REST API for kb-explorer (`KnowledgeApiController`). |
| `io.kbserver.chat` | Chat over the knowledge base: the endpoint (`ChatApiController`), the tool loop (`KnowledgeChatService`), its sources (`ChatSources`), prompt (`ChatPrompts`), wiring (`ChatConfig`), settings (`ChatProperties`), the provider choice (`ChatProviderEnvironment`) and the API key's log filter (`ApiKeyLogGuard`). |

## Core features

### MCP tools

| Tool | When an agent calls it | What it returns |
|---|---|---|
| `getKnowledgeBaseOverview(repository?, category?, detailed?, type?)` | Once at the start of a session; again with a filter and `detailed=true` to look closer at one area. | Index statistics and the repositories (unavailable ones marked). Compact by default: each repository's categories with counts, then one line per document with title, path, type, status, trust tier and a STALE marker. `detailed=true` adds tags, version, a one-line summary and the section anchors. `category` is a top-level folder, `type` a document type. An unknown repository, category or type lists the known ones. The compact default keeps a few hundred documents within MCP clients' tool-output limits. |
| `searchKnowledgeBase(query, topK?, category?, status?, type?, tag?, repository?, relatedTo?, relatedDepth?)` | For any "where do the docs say…" question. | The top section hits (`topK` 5 by default, at most 20), each labelled with its repository, `path#anchor` citation, breadcrumb, line range, type, status, trust and an excerpt. Hybrid by default; states its mode and how many further matches exist. `relatedTo` (a path, an `id` or a name) limits the search to that document and the documents related to it, in both directions; `relatedDepth` (1 to 3) widens that. An unknown repository gives an empty result that lists the known ones. An unknown or ambiguous `relatedTo` returns no results and says why; it never falls back to searching everything. |
| `readKnowledgeBase(path, anchor?, offset?, limit?)` | To read a cited section, or a whole document, before relying on it. | The exact section text with its line range, or the whole document with its metadata, repository, names, outline, outgoing links, "cited by" and typed relations. `offset` and `limit` page through long documents by character. |
| `getRelatedKnowledge(entity, relation?, direction?, type?, depth?)` | For "what does this depend on", "which guides cover this": questions that follow a relationship instead of matching text. | The documents related to `entity` (a path, an `id` or a name), grouped by direction and relation name, with path, title, type and status. `depth` (default 1, at most 3) follows the relations further and states the distance. Unresolved targets are listed as such. An unknown entity is a tool error; a name shared by several documents lists the candidates. |
| `ping` | To check that the client discovered the tools. | `pong` |

Parameters marked `?` are optional in the tool schema: leave them out instead of sending placeholder
values.

MCP clients that cache the tool list need a reconnect to see a new or changed tool.

### Open Knowledge Format

Documents may carry [Open Knowledge Format](https://github.com/GoogleCloudPlatform/open-knowledge-format)
YAML front matter: `type`, `title`, `description`, `tags`, `status`, `version`, `verified`,
`stale_after` and `aliases`. The server uses it for filters, trust tiers, staleness and lookup of
moved documents (`aliases` are the former ids of a moved document). Documents without front matter are served too.
`index.md` and `log.md` are navigation: readable, not searched.

### Relations

Search finds text that resembles a question; it cannot follow a relationship. For that, documents
declare typed relations in front matter, and `ConceptRelations` holds them as a graph:

```yaml
id: loan-lifecycle
names: [Loans, Borrowing]            # other names of the same thing
relations:                           # relation name -> one target or a list
  dependsOn: [catalogue, membership] # a target is a path, an id or a name
```

- **The documents stay the source of truth.** The graph is built in memory from the front matter on
  first use after each index build. Nothing is written.
- **The vocabulary belongs to the repositories.** Relation names and document types are free text.
  The server gives none of them a meaning, validates none and derives no inverse or transitive
  relations. Check your vocabulary in the knowledge repository's own CI if you want one.
- **A target is a path, an `id` or a name**, tried in that order. A path is
  `<repository>/<path>`, `/<path from the repository root>` or relative to the declaring document.
  Ids and names ignore case. When an id or name exists in several repositories, the declaring
  document's own repository wins; if it is still ambiguous, the target stays unresolved. Targets
  only match known documents, so a target cannot reach outside the repositories.
- **Unresolved targets are kept and marked**, like broken links; they are never an error. A
  `relations` value that is not a mapping is ignored.
- **Walks go one direction at a time**, breadth first, up to three steps. A document is listed at
  its shortest distance, once per relation name that reaches it there, and the start document is
  never listed, so cycles end. For a `relatedTo` search, each direction is walked on its own.
- **Existing keys as relations.** `knowledge.relations.keys` names front matter keys to read as
  relations, for example `partOf` and `owner`. For a document with
  `partOf: /concepts/catalogue.md`, the relation is `partOf` and its value (one text or a list)
  gives the targets, resolved as above. Keys are matched exactly as written; `relations` and
  `names`, in any case, cannot be configured. A `relations` block still counts, and the same
  relation from both is listed once. The list applies to all repositories and is empty by default.
  Choose keys that hold references: a key with free text only produces unresolved targets.

Examples with the sample repository: `getRelatedKnowledge("Loans")` lists what the loan lifecycle
depends on and what depends on, explains or decides it. `getKnowledgeBaseOverview(type="Guide")`
lists all guides. `searchKnowledgeBase("grace period", relatedTo="Loans")` searches only the loan
lifecycle and the documents related to it, and says how many documents that was.

### Resources and prompts

- **Resources.** Every document is an MCP resource, `kb://<repository>/<path>`. Clients such as
  Claude Code and Claude Desktop can attach a whole document to a conversation without a tool call.
- **Prompts.** Two reusable workflows for spec-driven work:
  - `implement-from-spec(spec, feature)`: read the spec, restate its constraints with citations,
    write tests first, implement traceably and report gaps in the spec.
  - `validate-against-spec(file, spec)`: compare code with the governing spec section by section
    and report findings as severity, location, citation and fix, including what already complies.

### REST API

Served under `/api/kb` with the `local` and `dev` profiles, for kb-explorer.

| Endpoint | Returns |
|---|---|
| `GET /repositories` | `[{name, available, documentCount}]`, without host paths |
| `GET /documents?repository=` | Document metadata, optionally of one repository |
| `GET /documents/read?path=` | The document's content |
| `GET /documents/sections?path=` | Its section outline |
| `GET /documents/links?path=` | Its outgoing links and backlinks |
| `GET /documents/relations?path=` | `{names, outgoing: [{relation, target, title, targetText}], incoming: [{relation, source, title}]}`, one step. An unresolved target has `target` and `title` null. Empty lists for an unknown path. |
| `GET /search/keyword?query=&repository=` | BM25 hits, each with its `repository` |
| `GET /search/semantic?query=&repository=` | Vector hits |
| `GET /search/hybrid?query=&repository=` | Fused hits |
| `GET /health` | Status and document count |
| `GET /chat/status` | `{available, provider, model, reason}`: whether chat answers, through which provider and model, and why not |
| `POST /chat` | Body `{messages: [{role: "user" \| "assistant", content}]}`, ending with the question. Streams `text/event-stream`: `text` `{text}` and `tool` `{name}` events, then one `done` `{sources, incomplete}` or `error` `{message}` |

These errors have an RFC 7807 `application/problem+json` body: `400` for an unknown `repository` or a `topK`
below 1, and `404` when `/documents/read` or `/documents/sections` gets a path that names no document
in the repositories (a path that leads outside them gets the same answer). CORS allows the
Vite dev server origins `http://localhost:5173` to `5177`.

### Chat

`POST /api/kb/chat` answers a question from the knowledge base. It is off by default
(`knowledge.chat.enabled`).

- **How it answers.** The question goes to the chat model with a system prompt and the knowledge
  tools (`searchKnowledgeBase`, `readKnowledgeBase`, `getKnowledgeBaseOverview`,
  `getRelatedKnowledge`). The server runs each tool call the model asks for and sends the result
  back, step by step, until the model answers. The tools are the ones MCP clients get, so paths stay
  confined to the repositories.
- **Provider.** `knowledge.chat.provider` chooses the model, at startup:
  - `ollama` (default): any Ollama model with tool calling, e.g. `ollama pull qwen3:4b`, named by
    `knowledge.chat.model` (or `spring.ai.ollama.chat.options.model`).
  - `anthropic`: Claude through the Anthropic API, `claude-haiku-5-5` unless `knowledge.chat.model`
    (or `spring.ai.anthropic.chat.options.model`) names another. The key comes only from the
    `ANTHROPIC_API_KEY` environment variable, an API key from the Claude Console. **The questions,
    the conversation and the document excerpts the tools return are sent to Anthropic.**

  Only the selected provider's chat model is created (`ChatProviderEnvironment` sets
  `spring.ai.model.chat`); embeddings stay on Ollama. Without a key, or with an unknown provider,
  the server starts as usual and the chat status says why chat is unavailable. The key never
  appears in the status, an error or the log: error messages are redacted, and `ApiKeyLogGuard`
  drops any log line that contains it. The tool loop is the same for both: the code uses Spring
  AI's provider-neutral `ChatModel`.

  `knowledge.chat.model` applies to whichever provider is selected, so clear it (or name a Claude
  model) when switching from Ollama to Anthropic. Setting Spring AI's own `spring.ai.model.chat`
  overrides the provider choice and bypasses these checks; set `knowledge.chat.provider` instead.
- **Ollama settings.**
  - `spring.ai.ollama.chat.options.num-ctx: 8192` (default). Ollama's own default of 4096 tokens
    silently drops part of the prompt once a document is read, so answers get worse without an
    error. A larger context costs GPU memory.
  - `spring.ai.ollama.chat.options.think-option`: not set by default, so the model decides. `false`
    makes hybrid models (the original qwen3) answer sooner. Thinking-only models, such as Ollama's
    current `qwen3:4b` (Qwen3-4B-2507), do not stop reasoning: they write it into the answer.

  Measured on a 6 GB laptop GPU (RTX 3060) with `qwen3:4b` at 8192: 3.9 GB of VRAM (plus 0.6 GB
  for `mxbai-embed-large`), and correct answers with sources after about 2 minutes, most of it
  hidden reasoning. Larger models spill onto the CPU and get much slower. For faster local answers,
  try a non-thinking model (e.g. `qwen3:4b-instruct`); for better and faster ones, the `anthropic`
  provider. Ollama unloads idle models when it needs room, but not memory held by other programs.
- **Streaming.** The server passes each piece of text on as it arrives, so how smoothly an answer
  appears depends on the model. Measured against the Anthropic API on 2026-12-30: after a tool call,
  `claude-haiku-5-5` (the default) streams word by word, while `claude-sonnet-5-5` and
  `claude-sonnet-5-6` send the whole answer at once when it is finished. No request setting that was
  tried changes that. Until the text comes, kb-explorer shows what the answer is doing.
- **Sources.** The final `done` event lists the documents the tools found or read, each once, in
  first-seen order. Only real document paths are listed; the model's own text never adds one.
- **Limits.**
  - Only the last 21 messages are sent: 10 earlier exchanges plus the question.
  - Each message is cut to `max-message-chars` and each tool result to `max-tool-result-chars`.
  - After `max-steps` tool calls the answer ends with `incomplete: true`.
- **Errors.**
  - An invalid conversation is a `400` and chat being off or without a model is a `503`, both
    Problem+JSON and both before any model call.
  - A model failure during the answer (for example, Ollama unreachable or a rejected API key) ends
    the stream with an `error` event.
- **The conversation is not stored.** kb-explorer keeps it in the browser.

## Run

Prerequisites:

- **Java 25.** The Gradle toolchain resolves it.
- **Ollama**, optional, for semantic search: install it from https://ollama.com, then
  `ollama pull mxbai-embed-large`. Or an OpenRouter API key, see [Configuration](#configuration).

**Over stdio**, the way an MCP client starts it:

```bash
./run-server.sh        # Linux and macOS
.\run-server.ps1       # Windows
```

The script builds the jar (without tests) and starts it with the default profile, which speaks MCP
over stdin and stdout and serves the bundled sample repository. Stdout carries only MCP messages;
logs go to `logs/` (and OTLP when enabled). To serve your own repository:

```bash
KNOWLEDGE_REPOSITORIES_0_NAME=handbook KNOWLEDGE_REPOSITORIES_0_PATH=/path/to/handbook ./run-server.sh
```

**Over HTTP**, as a long-running server with MCP at `http://localhost:8091/mcp` and the REST API at
`/api/kb`, with the `local` profile:

```bash
./gradlew bootRun --args='--spring.profiles.active=local'
```

**With Docker Compose**, together with kb-explorer: `docker compose up -d --build` from the
repository root (see the [root README](../README.md#quick-start)). The image runs the `dev`
profile.

### Register it with an MCP client

**Claude Code** (`.mcp.json`), over HTTP:

```json
{ "mcpServers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

**Claude Code or Claude Desktop**, over stdio (the client starts the server):

```json
{ "mcpServers": { "knowledge": { "command": "/path/to/knowledge-server/kb-server/run-server.sh" } } }
```

**VS Code and GitHub Copilot** (`.vscode/mcp.json`):

```json
{ "servers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

## Configuration

All settings live in `src/main/resources/application.yml` and can be overridden by profile files,
environment variables or a `.env` file in the working directory.

```yaml
knowledge:
  repositories:                 # name = path prefix; path = directory (absolute or relative)
    - name: handbook
      path: ../handbook
      search-exclude: [drafts]  # optional: folders whose pages search leaves out
    - name: decisions
      path: /srv/knowledge/adr
  relations:
    keys: [partOf, owner]       # front matter keys read as relations; none by default
  index:
    cache-dir: .kb-index          # embedding cache
    min-section-chars: 200        # merge smaller sections with a neighbour
    max-section-chars: 6000       # split larger sections at paragraph boundaries
    embeddings:
      enabled: true               # false = BM25-only, no provider needed
      provider: ollama            # ollama | openrouter
      model: ""                   # empty = mxbai-embed-large or baai/bge-m3; at most 1024 dimensions
      # query-prefix: "query: "   # unset = the instruction of mxbai-embed-large for it, else none
      document-prefix: ""
      batch-size: 16
      openrouter:
        api-key: ${OPENROUTER_API_KEY:}  # environment only, never in a file you commit
        data-collection: deny     # only hosts that do not collect data; allow = any host
  chat:
    enabled: false                # POST /api/kb/chat answers only when true
    provider: ollama              # ollama | anthropic
    model: qwen3:4b               # a chat model with tool calling; empty = the provider's default
    max-steps: 8                  # tool calls per question
    max-history-messages: 21      # 10 earlier exchanges + the question
    max-message-chars: 8000
    max-tool-result-chars: 20000

spring:
  ai:
    anthropic:
      api-key: ${ANTHROPIC_API_KEY:}  # environment only, never in a file you commit
      chat:
        options:
          model: claude-haiku-5-5
          max-tokens: 2048
    ollama:
      base-url: http://localhost:11434
      chat:
        options:
          num-ctx: 8192             # context size of the chat model
          # think-option: false     # only for hybrid models; unset = the model decides
      embedding:
        options:
          model: mxbai-embed-large
```

The default configuration serves the sample repository, `../examples/sample-knowledge`, as
`sample`. Repository names are lowercase (`[a-z0-9][a-z0-9._-]*`) and unique; a bad or duplicate
name fails startup. The environment form is `KNOWLEDGE_REPOSITORIES_0_NAME` and
`KNOWLEDGE_REPOSITORIES_0_PATH`, then `_1_` and so on, and `KNOWLEDGE_RELATIONS_KEYS=partOf,owner`.
`search-exclude` of a repository (`KNOWLEDGE_REPOSITORIES_0_SEARCHEXCLUDE=drafts,archive/old`) lists
folders, relative to its directory, whose pages search leaves out: they get no index entry and are
not sent to an embedding provider. They are still listed, readable and linked. An absolute folder,
or one with `..`, fails startup; a folder that does not exist is logged. Set it in the same place as
the repository's name and path: the environment replaces the list of the configuration file, it does
not add to it. When one repository lies inside another, list the inner one first: search names a
document after the first repository that contains it, and applies its folders.
Chat is `KNOWLEDGE_CHAT_ENABLED=true` with `KNOWLEDGE_CHAT_PROVIDER` (`ollama` or `anthropic`),
`KNOWLEDGE_CHAT_MODEL=<model>` and, for Anthropic, `ANTHROPIC_API_KEY`.

**Embeddings through OpenRouter** need `KNOWLEDGE_INDEX_EMBEDDINGS_PROVIDER=openrouter` and
`OPENROUTER_API_KEY`. The text of every indexed section and every search query are then sent to
OpenRouter and the host of the model. If no host of the model accepts `data-collection: deny`,
OpenRouter answers 404 and search stays keyword only; choose another model or `allow`.

**Changing the embedding model** (`KNOWLEDGE_INDEX_EMBEDDINGS_MODEL`) also means setting its prefixes.
An unset `query-prefix` is right for `mxbai-embed-large` and for models without one. The index holds
vectors of at most 1024 dimensions; with a model that returns more, search stays keyword only. Choose a model that takes a section of
`max-section-chars` (6000 characters, about 1500 to 2000 tokens): sections it refuses stay keyword only,
and many of them can keep new sections from getting a vector:

| Model | `query-prefix` | `document-prefix` |
|---|---|---|
| `mxbai-embed-large` (default of Ollama) | `Represent this sentence for searching relevant passages: ` | _(none)_ |
| `nomic-embed-text` | `search_query: ` | `search_document: ` |
| `bge-m3`, on OpenRouter `baai/bge-m3` (its default) | _(none)_ | _(none)_ |
| `snowflake-arctic-embed2` | `query: ` | _(none)_ |

**Profiles:**

| Profile | Web server | MCP transport | Purpose |
|---|---|---|---|
| _(default)_ | none | stdio | What a client starts as a subprocess (`run-server.sh`, `run-server.ps1`). |
| `local` | reactive, :8091 | streamable HTTP at `/mcp` | MCP and the REST API, with debug logging. |
| `dev` | reactive, :8091 | streamable HTTP at `/mcp` | MCP and the REST API, as run by Docker Compose. |

The profile is the only switch for the transport (`spring.ai.mcp.server.stdio` is `true` in the
default profile and `false` in `local` and `dev`); there is no separate transport setting.

**Telemetry.** Traces, metrics and logs are exported over OTLP only when
`OTLP_EXPORT_ENABLED=true`, to `OTLP_ENDPOINT` (default `http://localhost:4318`). Trace sampling is
`TRACING_SAMPLING_PROBABILITY` (default `0.1`), and `DEPLOYMENT_ENVIRONMENT` (default `local`) is
added to the resource attributes.

## Testing

```bash
./gradlew check
```

One class: `./gradlew test --tests 'io.kbserver.<package>.<Class>'`. `RepositoryNeutralityTest`
keeps the repository free of names of any particular knowledge repository, and keeps test fixtures
in the lending-library domain of `examples/sample-knowledge` (no trading-domain identifiers).

**Retrieval eval.** `RetrievalEvalTest` (tagged `eval`) runs golden queries against a knowledge
repository and computes document-level recall@5 and MRR. It measures keyword search only, so it needs
no embedding provider, and the build fails if either figure drops below its floor. By default it runs
`src/test/resources/retrieval-evals/golden-queries.yaml` against the sample repository. To evaluate
your own repository, keep a golden set next to it and run:

```bash
./gradlew test --tests '*RetrievalEvalTest' \
  -Pkb.eval.repository=<name>=<directory> -Pkb.eval.golden=<golden-queries.yaml>
```

To measure semantic and hybrid search too, add `-Pkb.eval.embeddings=openrouter` (with
`OPENROUTER_API_KEY` in the environment) or `ollama`, and optionally `-Pkb.eval.embeddings.model=<model>`.
The eval then starts the application without a web server and measures its own wiring. With OpenRouter
this sends the repository's text and the queries to the provider. Vectors are kept in
`build/eval-index`, so a second run sends only the queries and what changed. The run fails, rather than report wrong
figures, when a section or a query has no vector. `-Pkb.eval.search-exclude=<folder>,<folder>` leaves
folders out as the server setting does, and `KNOWLEDGE_RELATIONS_KEYS` in the environment sets the
relation keys.

A golden file has `queries` and, optionally, `everyday`: queries in the words of someone who does not
know the terms of the pages. Each set has its own figures per mode; the floors apply to keyword search
on `queries` only. A query with `relatedTo` (path, id or name) and `relatedDepth` is limited to related
pages, as in `searchKnowledgeBase`. The file may set its own floors (`baseline: {recallAt5, mrr}`) and
list top-level folders that need no query (`excludeFolders`). A change to retrieval (analyzer, chunking, fusion, embedding
model, prefixes) re-runs the eval and moves the floors: up on improvement, never silently down.

**Adding a tool.** Annotate a method with `@Tool` on a `@Component`, list the component in
`McpToolsConfig.tools(...)`, and add the tool to the [MCP tools](#mcp-tools) table: the
[documentation check](../tools/docs-check) fails until the table and the code agree.
