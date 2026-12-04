# knowledge-server

A general-purpose knowledge server for coding agents and people:

- **[kb-server](kb-server)** is an MCP and REST server. It indexes one or more knowledge
  repositories (folders of markdown) with hybrid BM25 + semantic search and serves them, with
  stable citations, to Claude Code, GitHub Copilot, Claude Desktop, Cursor and any other MCP
  client.
- **[kb-explorer](kb-explorer)** is a React web UI for browsing and searching the same
  repositories.

Nothing in either component knows about a particular domain: the knowledge repositories are
configuration. A small sample repository, a fictional lending library, ships in
[examples/sample-knowledge](examples/sample-knowledge) for the tests and as a demo.

## Quick start (Docker Compose)

```bash
docker compose up -d --build
```

| What | Where |
|---|---|
| MCP endpoint (streamable HTTP) | http://localhost:8091/mcp |
| REST API | http://localhost:8091/api/kb |
| Web UI | http://localhost:8097 |

By default the stack serves the sample repository. To serve your own, copy `.env.example` to
`.env` and set:

```bash
KB_REPO_NAME=handbook          # the repository's name: the prefix of every document path
KB_REPO_PATH=../handbook       # its directory on the host, mounted read-only

KB_REPO2_NAME=wiki             # optional: a second repository, served alongside the first
KB_REPO2_PATH=../wiki

#KB_RELATION_KEYS=partOf,owner # optional: front matter keys to read as relations (see below)
```

Leave `KB_REPO2_*` unset for a single repository. For a third, copy the second slot in
`docker-compose.yml` (its two environment entries and its volume).

Semantic search uses an Ollama on the Docker host (`ollama pull mxbai-embed-large`). Without it,
or with `EMBEDDINGS_ENABLED=false`, search runs BM25-only. OpenTelemetry export is off unless
`OTLP_EXPORT_ENABLED=true`.

## Configuration

A knowledge repository is a **name** and a **directory**. Every document is addressed as
`<name>/<path within the directory>`, so citations from different repositories never collide,
and search can be limited to one repository. A repository whose directory does not exist is
reported as unavailable, and the others are still served.

Several repositories, in `kb-server/src/main/resources/application.yml` or an override:

```yaml
knowledge:
  repositories:
    - name: handbook
      path: /srv/knowledge/handbook
    - name: decisions
      path: /srv/knowledge/adr
```

As environment variables (Docker Compose, CI): `KNOWLEDGE_REPOSITORIES_0_NAME`,
`KNOWLEDGE_REPOSITORIES_0_PATH`, then `_1_`, `_2_`, and so on, each with a matching volume.

Documents are markdown. Optional [Open Knowledge Format](https://github.com/GoogleCloudPlatform/open-knowledge-format)
front matter (type, title, description, tags, status, `verified`, `stale_after`, `aliases`) adds
filters, trust tiers, staleness and moved-document lookup. `index.md` and `log.md` are navigation.

Documents can also say how they relate to each other. `relations` maps a relation name to its
targets, and a target is a document path, a front matter `id` or one of a document's `names`:

```yaml
id: loan-lifecycle
names: [Loans, Borrowing]
relations:
  dependsOn: [catalogue, membership]
```

The relation names and document types are yours to choose; the server gives none of them a meaning.

If your documents already name related documents in front matter keys of their own (say
`partOf: /concepts/catalogue.md` or `owner: [membership]`), list those keys in
`knowledge.relations.keys` (Docker Compose: `KB_RELATION_KEYS=partOf,owner` in `.env`). Each such
key is then read as a relation named after the key, in addition to any `relations` block, so the
fact does not have to be written twice.

## MCP clients

**Claude Code** (`.mcp.json`):
```json
{ "mcpServers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

**VS Code / Copilot** (`.vscode/mcp.json`):
```json
{ "servers": { "knowledge": { "type": "http", "url": "http://localhost:8091/mcp" } } }
```

To let the client start the server itself over stdio, see [kb-server/README.md](kb-server/README.md).

The tools are `getKnowledgeBaseOverview` (compact by default, with optional `repository`,
`category` and `type` filters and a `detailed` flag), `searchKnowledgeBase` (with an optional
`repository` filter, and `relatedTo` to search only one document and the documents related to it),
`readKnowledgeBase` and `getRelatedKnowledge` (the documents related to one
document through its `relations`, in both directions). Every document is also an MCP resource (`kb://<repository>/<path>`),
and two prompts, `implement-from-spec` and `validate-against-spec`, support spec-driven work. How
it works: [kb-server/docs/ARCHITECTURE.md](kb-server/docs/ARCHITECTURE.md).

## Development

| Component | Build and test | Run locally |
|---|---|---|
| kb-server (Java 25, Spring Boot) | `cd kb-server && ./gradlew check` | `./gradlew bootRun --args='--spring.profiles.active=local'` |
| kb-explorer (React, Vite) | `cd kb-explorer && npm ci && npm run build` | `npm run dev` (proxies `/api` to :8091) |

End-to-end check of the Compose stack (exit 0 means all checks passed):

```powershell
./scripts/compose-smoke-test.ps1 [-RepoName handbook -RepoPath ../handbook] [-ServerPort 18091 -UiPort 18097]
```

## Retrieval eval

The kb-server tests include a retrieval eval (recall@5 and MRR over golden queries, BM25-only).
By default it runs the sample repository's golden set. To evaluate your own repository, keep a
golden set next to it and run:

```bash
cd kb-server
./gradlew test --tests '*RetrievalEvalTest' \
  -Pkb.eval.repository=<name>=<directory> -Pkb.eval.golden=<golden-queries.yaml>
```

The format is described in `kb-server/src/test/resources/retrieval-evals/golden-queries.yaml`.

---

The two components were migrated from an earlier monorepo, where they served a single
project's knowledge base; this repository is their general-purpose successor.
