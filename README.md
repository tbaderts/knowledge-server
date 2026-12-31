<p align="center">
  <img src=".github/readme/banner.svg" alt="Knowledge Server: cited, section-level search over your markdown, for coding agents and the people who work with them" width="100%">
</p>

Point it at one or more folders of markdown (specifications, concepts, decisions, guides). Agents
get hybrid keyword and semantic search through the Model Context Protocol (MCP), every hit carries a
stable `repository/path#anchor` citation, and people browse and search the same knowledge in a web
UI. It runs locally in one JVM plus a static web app, with no external services required.

## Overview

- **[kb-server](kb-server)** is an MCP and REST server. It indexes the knowledge repositories with
  BM25 and semantic search, fused by Reciprocal Rank Fusion, and serves them to Claude Code, GitHub
  Copilot, Claude Desktop, Cursor and any other MCP client.
- **[kb-explorer](kb-explorer)** is a React web UI for browsing and searching the same
  repositories: trees by type or folder, hybrid search, documents with their links and relations.

Nothing in either component knows about a particular domain: the knowledge repositories are
configuration. A small sample repository, a fictional lending library, ships in
[examples/sample-knowledge](examples/sample-knowledge) for the tests and as a demo.

## Architecture

![System architecture: coding agents call kb-server over MCP, people use kb-explorer, which calls kb-server's REST API; kb-server reads the knowledge repositories and optionally uses Ollama or OpenRouter for embeddings](.github/readme/architecture.svg)

- **Agents** speak MCP to kb-server, over stdio (the agent starts the server) or streamable HTTP
  at `/mcp`. **People** use kb-explorer, which calls kb-server's REST API under `/api/kb`.
- **kb-server** reads the repositories read-only at startup and builds an in-memory Lucene index
  with one entry per markdown section. Keyword search always works; semantic search joins in when a
  local Ollama is reachable or OpenRouter is configured, and each answer says which mode ran.
- **Nothing is written** into the repositories, and nothing leaves the machine unless you turn
  on a hosted provider (OpenRouter for embeddings, Anthropic for chat) or OTLP export.

### Request flow

![Request flow: getKnowledgeBaseOverview once, then searchKnowledgeBase returns cited section hits from BM25 and vector search fused by RRF, then readKnowledgeBase reads the cited section](.github/readme/request-flow.svg)

An agent orients itself once with `getKnowledgeBaseOverview`, searches with `searchKnowledgeBase`,
and reads the cited section with `readKnowledgeBase(path, anchor)` before relying on it. The
citation it receives is the argument of the next read, and the reference it puts in code or a
review. How the engine works inside: [kb-server › Architecture](kb-server/README.md#architecture).

## Components

| Component | What it is | Port |
|---|---|---|
| [kb-server](kb-server/) | MCP and REST server: indexing, hybrid search, relations (Java 25, Spring Boot, Spring AI, Lucene) | 8091 |
| [kb-explorer](kb-explorer/) | Web UI for browsing and searching (React, Vite, Tailwind CSS) | 8097 |
| [tools/docs-check](tools/docs-check/) | The documentation check that CI runs on this repository (Node.js) | — |
| [tools/agent-evals](tools/agent-evals/) | Agent evals: an agent answers questions through kb-server over MCP, scored in MLflow by code checks and LLM judges (Python) | — |

## Quick start

```bash
docker compose up -d --build
```

| What | Where |
|---|---|
| MCP endpoint (streamable HTTP) | http://localhost:8091/mcp |
| REST API | http://localhost:8091/api/kb |
| Web UI | http://localhost:8097 |

By default the stack serves the sample repository. Semantic search uses an Ollama on the Docker
host (`ollama pull mxbai-embed-large`); without it, or with `EMBEDDINGS_ENABLED=false`, search runs
BM25-only. A computer without Ollama can use [OpenRouter](#configuration) instead. OpenTelemetry export is off unless `OTLP_EXPORT_ENABLED=true`. For the
[agent evals](tools/agent-evals/), `docker compose --profile evals up -d` also starts an MLflow
tracking server with its UI on http://localhost:5000 (`MLFLOW_PORT`).

To check the running stack end to end (exit code 0 means every check passed):

```powershell
./scripts/compose-smoke-test.ps1 [-RepoName handbook -RepoPath ../handbook] [-ServerPort 18091 -UiPort 18097]
```

## Configuration

To serve your own repositories with Docker Compose, copy `.env.example` to `.env` and set:

```bash
KB_REPO_NAME=handbook          # the repository's name: the prefix of every document path
KB_REPO_PATH=../handbook       # its directory on the host, mounted read-only
#KB_REPO_SEARCH_EXCLUDE=drafts,archive/old # optional: folders that search leaves out (see below)

KB_REPO2_NAME=wiki             # optional: a second repository, served alongside the first
KB_REPO2_PATH=../wiki
#KB_REPO2_SEARCH_EXCLUDE=

#KB_RELATION_KEYS=partOf,owner # optional: front matter keys to read as relations (see below)
```

Leave `KB_REPO2_*` unset for a single repository. For a third, copy the second slot in
`docker-compose.yml` (its three environment entries and its volume). `.env.example` also lists the
host ports (`SERVER_PORT`, `UI_PORT`, and `MLFLOW_PORT` for the optional MLflow service), the Ollama URL and the OTLP settings.

**Semantic search.** Two providers can compute the embeddings:

- **Ollama** (default, local): `ollama pull mxbai-embed-large`.
- **OpenRouter** (hosted, no GPU needed). Set `EMBEDDINGS_PROVIDER=openrouter` and
  `OPENROUTER_API_KEY` in `.env`. The text of every indexed page and every search query are then sent
  to OpenRouter and the host of the model, so use it only for repositories that may leave the
  machine. By default only hosts that do not collect data are used (`OPENROUTER_DATA_COLLECTION=deny`).

`EMBEDDINGS_MODEL` names another model of the chosen provider. Without a key, or when the provider
fails, search is keyword only and the log says why (see
[kb-server › Configuration](kb-server/README.md#configuration)).

**Chat.** kb-explorer's Chat view answers questions from the knowledge base through kb-server. It
is off by default. Two providers can answer:

- **Ollama** (default, local). Pull a chat model with tool calling into the same Ollama
  (`ollama pull qwen3:4b`) and set `CHAT_ENABLED=true` and `CHAT_MODEL=qwen3:4b` in `.env`.
- **Anthropic** (hosted Claude). Set `CHAT_ENABLED=true`, `CHAT_PROVIDER=anthropic` and
  `ANTHROPIC_API_KEY` (a Claude Console API key) in `.env`. Questions and the document excerpts the
  tools return are then sent to Anthropic, so use it only for repositories that may leave the
  machine.

Outside Docker the settings are `knowledge.chat.enabled`, `knowledge.chat.provider` and
`knowledge.chat.model` (see [kb-server › Chat](kb-server/README.md#chat)). Like the rest of the
server it has no authentication, and each question costs model time (or money, with Anthropic), so
keep it on a trusted network.

**Repositories.** A knowledge repository is a **name** and a **directory**. Every document is
addressed as `<name>/<path within the directory>`, so citations from different repositories never
collide, and search can be limited to one repository. A repository whose directory does not exist
is reported as unavailable, and the others are still served. Outside Docker, list them in
`kb-server/src/main/resources/application.yml` or an override:

```yaml
knowledge:
  repositories:
    - name: handbook
      path: /srv/knowledge/handbook
      search-exclude: [drafts, archive/old]   # optional
    - name: decisions
      path: /srv/knowledge/adr
```

or as environment variables: `KNOWLEDGE_REPOSITORIES_0_NAME`, `KNOWLEDGE_REPOSITORIES_0_PATH`, then
`_1_`, `_2_` and so on. `search-exclude` names folders whose pages search leaves out and does not
send to an embedding provider, such as drafts or generated material; they can still be opened and
linked. The full reference is in
[kb-server › Configuration](kb-server/README.md#configuration).

**Documents** are markdown. Optional [Open Knowledge Format](https://github.com/GoogleCloudPlatform/open-knowledge-format)
front matter (type, title, description, tags, status, `verified`, `stale_after`, `aliases`) adds
filters, trust tiers, staleness and moved-document lookup. `index.md` and `log.md` are navigation.

**Relations.** Documents can say how they relate to each other. `relations` maps a relation name to
its targets, and a target is a document path, a front matter `id` or one of a document's `names`:

```yaml
id: loan-lifecycle
names: [Loans, Borrowing]
relations:
  dependsOn: [catalogue, membership]
```

The relation names and document types are yours to choose; the server gives none of them a meaning.
If your documents already name related documents in front matter keys of their own (say
`partOf: /concepts/catalogue.md` or `owner: [membership]`), list those keys in
`knowledge.relations.keys` (Docker Compose: `KB_RELATION_KEYS=partOf,owner`). Each such key is then
read as a relation named after the key, so the fact does not have to be written twice.

## MCP clients

**Claude Code** (`.mcp.json`):

```json
{ "mcpServers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

**VS Code and GitHub Copilot** (`.vscode/mcp.json`):

```json
{ "servers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

To let the client start the server itself over stdio, see [kb-server › Run](kb-server/README.md#run).

| Tool | Use |
|---|---|
| `getKnowledgeBaseOverview` | Orientation: repositories, categories and one line per document. Filters `repository`, `category`, `type`; `detailed` for more. |
| `searchKnowledgeBase` | Hybrid search with cited section hits. Filters `repository`, `category`, `status`, `type`, `tag`; `relatedTo` searches one document and the documents related to it. |
| `readKnowledgeBase` | A cited section, or a whole document with its metadata, links and relations. |
| `getRelatedKnowledge` | The documents related to one document through its `relations`, in both directions. |
| `ping` | Health check for tool discovery. |

Every document is also an MCP resource (`kb://<repository>/<path>`), and two prompts,
`implement-from-spec` and `validate-against-spec`, support spec-driven work. Parameters and answers:
[kb-server › MCP tools](kb-server/README.md#mcp-tools).

## Development

| Component | Build and test | Run locally |
|---|---|---|
| kb-server (Java 25, Spring Boot) | `cd kb-server && ./gradlew check` | `./gradlew bootRun --args='--spring.profiles.active=local'` |
| kb-explorer (React, Vite) | `cd kb-explorer && npm ci && npm test` | `npm run dev` (proxies `/api` to :8091) |
| Documentation | `node tools/docs-check/docs-check.mjs` and `npm --prefix tools/docs-check test` | — |
| Agent evals (Python, uv) | `cd tools/agent-evals && uv run pytest` | `uv run agent-evals` |

- **Retrieval eval.** The kb-server tests include a retrieval eval (recall@5 and MRR over golden
  queries, keyword search only) against the sample repository. On request it also measures semantic and
  hybrid search with an embedding provider. To evaluate your own repository with your own
  golden set, see [kb-server › Testing](kb-server/README.md#testing). The golden-set format is
  described in `kb-server/src/test/resources/retrieval-evals/golden-queries.yaml`.
- **Agent evals.** The retrieval eval measures the index; the [agent evals](tools/agent-evals/)
  measure what an agent does with the MCP tools. Claude answers the questions of a dataset through
  kb-server, every run is traced in MLflow, and code checks (search then read, citations that
  resolve, expected documents read, tool calls) and LLM judges (correctness, relevance,
  groundedness) score it. They call a model, so they are run on demand, not in CI.
- **Continuous integration.** The `tests` workflow (`.github/workflows/tests.yml`) runs
  `./gradlew check` in kb-server and `npm ci` and `npm test` in kb-explorer on every push and pull
  request, in two parallel jobs. A failing test fails the build.
- **Documentation check.** [tools/docs-check](tools/docs-check/) checks the README structure, the
  diagrams, relative links, retired terms, the MCP tool list against the code and the stated ports
  against the configuration. CI runs it on every push and pull request, and `spec verify` runs it
  for every kb-server or kb-explorer ticket.
- **Spec workflow.** Changes go through the spec-driven workflow in [specs](specs/README.md):
  tickets in `specs/changes/`, rules in `specs/policies/`.

## License

[MIT](LICENSE) © 2026 Toni Badertscher. You may use, copy, modify and distribute the code,
provided the copyright notice and the licence text stay in copies.
