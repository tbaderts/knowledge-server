# Code and architecture review: knowledge-server

Date: 2026-12-24. Reviewed at commit `1f6d2be`.

## Summary

The design is sound for what this is: a small, local, read-only knowledge server. The packages have
clear jobs, retrieval is well thought out and measured, and test coverage is good. No rewrite is
needed.

Two defects should be fixed first:

1. **The server hands out files that are not documents.** Any file in a repository folder can be
   read, including `.env` and `.git/config`, and a symbolic link can lead outside the folder.
2. **One malformed link in one document breaks whole-document reads for every document**, over MCP.

Next come startup behaviour, error handling and network exposure. Most fixes are small. The one
structural change worth making is a single shared snapshot of the documents.

| Severity | Count | Meaning |
|---|---|---|
| High | 2 | Exposes data or takes a core function down |
| Medium | 9 | Wrong or fragile behaviour in realistic use |
| Low | 9 | Limited effect, or maintenance cost |

## Scope and method

Covered: kb-server, kb-explorer, Docker Compose, CI, and the agent-evals tool (read in part). Not
covered: the spec workflow engine, which is maintained elsewhere, and load or browser testing.

Each finding is marked:

- **Reproduced**: seen on a running server or by running the code, in a scratch copy.
- **From code**: concluded from reading; not triggered.

kb-explorer's lint, type check and production build all passed.

## High

### H1. Files that are not documents can be read, inside and outside the repository

*Reproduced.* `DocumentRepository.inside` (`DocumentRepository.java:224`) checks only that the
normalised path is under the root and is a regular file.

- `readKnowledgeBase("t/.env")` and `GET /api/kb/documents/read?path=t/.git/config` returned the
  files' contents.
- A link `good/link.md` pointing outside the repository was read, and its text was indexed and
  searchable. Policy P-02 says links that escape are refused.
- A plain `../` path was refused, as intended.

**Effect:** serving a folder that is also a Git checkout exposes its secrets to every client. With
hosted chat enabled, the model can read them too, which sends them to the provider.

**Fix:** serve only files that `isDocFile` accepts, skip hidden folders, and compare real paths
(`toRealPath`) with the real root, for both reading and listing. `inside` is also used to check that
links to images and other files exist, so keep that check separate from reading. Add tests for
`.env`, `.git/config` and an escaping link.

### H2. One malformed link breaks reads of all documents

*Reproduced.* `ConceptLinks.resolve` (`ConceptLinks.java:148`) calls `URLDecoder.decode`, which
throws on a stray `%`. Nothing catches it, so the whole link graph fails to build.

With one document containing `[x](100%.md)`, reading a different, valid document returned
"URLDecoder: Illegal hex characters in escape (%) pattern". `/documents/links` answered 500. The
graph is rebuilt, and fails again, on every such call until the document is corrected.

`URLDecoder` also turns `+` into a space, so a correct link to `a+b.md` is reported as broken (from
code).

**Fix:** decode percent escapes only, treat an undecodable target as a broken link, and guard each
document in the build so one failure cannot affect the others.

## Medium

### M1. The default Docker setup listens on every network interface

*Port bindings from code; the missing check reproduced.* `docker-compose.yml:43`, `:52` and `:67`
publish the server, the UI and MLflow on all interfaces. The README says there is no authentication
and to use a trusted network, but the default does not enforce that. `/mcp` also accepted a request
with `Host` and `Origin` set to `evil.example`, so it has no protection against DNS rebinding, where
a web page reaches a local server through the visitor's browser. Both containers use their image's
default user; neither Dockerfile sets one.

With Anthropic chat enabled, anyone who can reach the port can spend the owner's credit.

**Fix:** bind to `127.0.0.1` by default with a setting to widen it, check `Host` and `Origin` on
`/mcp` and `/api`, and run kb-server as a non-root user.

### M2. One unreadable folder stops the server from starting

*Reproduced.* With one folder without read permission in the repository, the process exited.
`Files.walk` throws `UncheckedIOException` while iterating, but `listAll` and `findAllDocFiles`
(`DocumentRepository.java:96`, `:248`) catch only `IOException`. The intent is that a problem
repository is reported, not fatal.

**Fix:** use `Files.walkFileTree`, log and skip what cannot be read.

### M3. While the index is being built, search says "No matches"

*Reproduced.* The index is published only after all embeddings are done
(`KnowledgeIndexService.java:154`). With a slow embedding service, a search during that time
returned "0 of 0 matching sections. No matches", and suggested other terms. An agent will conclude
that the topic is not documented. On a first run over a large repository this can last a while.

An Ollama that is switched off is handled well: keyword search was ready in about a second.

**Fix:** publish the keyword index first and swap in the vector index later. Until the first index
exists, say "the index is still being built", and report readiness in `/health`.

### M4. Ordinary client mistakes return HTTP 500

*Reproduced.* An unknown document path gives 500 on `/documents/read` and `/documents/sections`, and
so does `topK=-1` on search. The body is Spring's default error, not Problem+JSON as P-07 requires.
kb-explorer can therefore not tell "missing" from "server broken". Only an unknown repository is
handled (`KnowledgeApiController.java:193`).

**Fix:** one `@RestControllerAdvice` that maps missing documents to 404 and invalid parameters to
400, and a `topK` limit like the MCP tool's (1 to 20, or a higher one for REST).

### M5. Remote images in answers and documents load automatically

*Rendering reproduced; the attack itself was not tried.* The Markdown renderer in
`ChatPanel.tsx:33` and `DocumentViewer.tsx:97` turns `![](https://…)` into an image request, and
nginx sets no Content-Security-Policy. A document with hidden instructions could make the chat model
put knowledge base text into an image address, which the browser would then send out.

**Fix:** do not render remote images in chat answers, and add a Content-Security-Policy that limits
`img-src` and `connect-src`.

### M6. Server and UI compute different section anchors

*Reproduced* by running both rules on the same headings:

| Heading | Server (`MarkdownAnchors.java:27`) | UI (`links.ts:78`) |
|---|---|---|
| Fees & Charges | `fees-charges` | `fees--charges` |
| snake_case name | `snakecase-name` | `snake_case-name` |

The UI follows GitHub's rule; the server says it does, but does not. So a citation from an agent may
not scroll to its section in kb-explorer. The server also numbers repeated headings (`dup-1`), while
the UI gives them all the same id.

**Fix:** follow GitHub's rule on the server, keep accepting the old anchors when reading, and test
both sides against one shared list of headings.

### M7. CI does not check everything that ships

*From code.* `tests.yml` runs the kb-server checks and the kb-explorer tests. It does not run
kb-explorer's lint, type check or production build, the Docker builds, or the agent-evals tests. A
type error would first appear in a Docker build on someone's machine.

**Fix:** add `npm run lint`, `tsc -b` and `vite build`, both image builds, and `uv run pytest`.

### M8. Known vulnerabilities in npm packages

*Reproduced* with `npm audit`: 16 findings (2 critical, 4 high, 8 moderate, 2 low). Leaving out
development tools, 4 remain: 2 high and 2 low.

- `vite` 7.3.7 (critical): remote code execution through a network-exposed development server. The
  shipped image serves static files with nginx and is not affected.
- `dompurify` 3.4.17 (high): shipped in the app; it affects an option for template languages.
- `es-toolkit` 1.53.0 (high) and `katex` 0.16.47 (low): shipped dependencies.

Whether the app can reach the vulnerable code was not checked.

**Fix:** run `npm audit fix`, retest, and add an update service such as Dependabot for npm, Gradle,
Docker and GitHub Actions.

### M9. Documents are re-read from disk on most calls, partly on server event threads

*From code.* `listAll()` walks the tree and reads and parses every file. It runs for each overview,
each chat question, and each `/documents` and `/repositories` request. The REST endpoints other than
semantic and hybrid search do this on the web server's event threads, where slow disk access holds
up other requests.

It is also inconsistent: a document added after startup appears in the overview and can be read, but
cannot be found by search. The README documents the index as a startup snapshot; it does not mention
this mix.

**Fix:** the shared snapshot described under Architecture. As a first step, move the blocking calls
to `boundedElastic`, as the semantic search already does.

## Low

| # | Finding | Basis | Suggested fix |
|---|---|---|---|
| L1 | A link ending in `#100%` throws while kb-explorer starts (`links.ts:68`), and there is no error boundary, so the page would stay blank. | Function reproduced, blank page from code | Catch the decoding error; add an error boundary |
| L2 | `/search/semantic` and `/search/hybrid` silently ignore `filterStatus` and `filterCategory`, which `/search/keyword` accepts. | Reproduced (hybrid) | Accept them on all three |
| L3 | The embedding cache keeps vectors of deleted and changed sections forever, and is written in place, so a crash can corrupt it (it is then rebuilt). | From code | Keep only current keys; write to a temporary file, then rename |
| L4 | Result counts mislead: the UI counts sections as "documents" (`SearchResults.tsx:89`), and "N of M matching sections" is capped by the candidate limit. | From code | Say "sections"; say "at least M" when capped |
| L5 | Names from the original project remain: `omsMermaidTheme`, `omsCodeTheme`, and metadata fields such as `priority` and `capability` (`OkfMetadata.java:45`), which its own comment calls "this project's keys". P-01 asks for none; the automated test misses names inside longer words. | From code | Rename the themes; move project fields to a generic map |
| L6 | Unused code: `DocumentRepository.clamp` and, outside tests, `MarkdownParser.readSection`. The rules for headings and code fences are repeated in several places. | From code | Delete; keep one scanner |
| L7 | If two documents claim the same former path, the one found first on disk wins (`DocumentRepository.java:159`). | From code | Sort the files and log the conflict |
| L8 | `rebuild()` closes the old index while a search may still use it (`KnowledgeIndexService.java:183`). Harmless today, because it runs only at startup. | From code | Use Lucene's `SearcherManager` before adding live re-indexing |
| L9 | The UI's main script is 1.76 MB (531 KB compressed). | Reproduced | Load Mermaid and the code highlighter on demand |

## Architecture

### What works well

- **One process, no required services.** Lucene runs in memory and Ollama is optional. This suits a
  developer tool.
- **Clear layers.** `docs`, `index`, `kb`, `api` and `chat` have separate jobs, and the retrieval
  code barely depends on Spring AI.
- **Thoughtful retrieval.** Sections are the unit of search, reading and citation. Rankings are
  fused by position, not by scores that cannot be compared, and an evaluation with minimum values
  runs in the normal test suite.
- **One set of tools.** Chat uses the same read-only tools as MCP clients, so behaviour and fixes
  apply to both.
- **Careful secret handling in chat.** The API key is removed from errors and blocked from logs.
- **Good engineering habits.** Written policies, contract tests through a real MCP client, and
  documentation checked against the code.

### Main recommendation: one shared document snapshot

Five parts keep their own view of the documents: the search index, the link graph, the relation
graph, the MCP resource list and the live file reads. They are built at different times and handle
errors differently. H2, M2, M3 and M9 all come from this.

Load the documents once into an immutable snapshot: path, content, metadata, sections, anchors,
links and relations. Isolate errors per document and report skipped ones. Every tool and endpoint
then reads from the current snapshot.

- **Gain:** consistent answers, no disk access per request, and one place to enforce H1.
- **Later:** re-indexing without a restart becomes building a new snapshot and swapping it in.
- **Cost:** document text stays in memory. For the intended size, up to a few hundred documents,
  that is small.

### Smaller points

- `KnowledgeBaseTools` (about 720 lines) mixes looking up, deciding and Markdown formatting. Moving
  the formatting out would make both easier to test.
- `KnowledgeIndexService.search` has many overloads with up to nine positional parameters, several
  of the same type. A `SearchRequest` record would prevent mixed-up arguments.
- REST and MCP apply different limits and filters to the same search. Shared request handling would
  keep them equal.

### What not to change

- **No external search engine or vector database.** Nothing at this scale calls for one.
- **No full user management** while the tool stays local. Safe defaults (M1) come first; add
  authentication only if it is to be shared.

## Suggested sequence

1. **Now:** H1 and H2, each as its own small ticket with tests.
2. **Next:** M1, M2, M4 and M8. All are contained changes.
3. **Then:** M3 and M9 together, through the shared snapshot. L7 and L8 fit in here.
4. **Alongside:** M5, M6 and M7, then the remaining low findings when the code is next touched.
