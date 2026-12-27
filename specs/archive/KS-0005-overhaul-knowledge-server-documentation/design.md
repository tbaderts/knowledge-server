# Design — KS-0005: Overhaul knowledge-server documentation

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- Documentation today: `README.md` (143 lines, no diagram, migration note at the end),
  `kb-server/README.md` (167 lines, links `docs/ARCHITECTURE.md` three times),
  `kb-explorer/README.md` (75 lines), `kb-server/docs/ARCHITECTURE.md` (457 lines, nine numbered
  sections, three Mermaid diagrams and an ASCII query pipeline).
- Facts the documents must match, read from the code:
  - MCP tools (`@Tool(name = …)`): `searchKnowledgeBase`, `readKnowledgeBase`,
    `getKnowledgeBaseOverview` (`io.kbserver.kb.KnowledgeBaseTools`), `getRelatedKnowledge`
    (`RelatedKnowledgeTool`), `ping` (`io.kbserver.tools.HealthTools`). All five are registered in
    `McpToolsConfig`. The current READMEs say "four MCP tools" and do not list `ping`.
  - `server.port: 8091` in `kb-server/src/main/resources/application.yml`; default profile is stdio
    (`web-application-type: none`), `local` and `dev` start the web server.
  - `docker-compose.yml`: kb-server `${SERVER_PORT:-8091}:8091`, kb-explorer `${UI_PORT:-8097}:80`.
  - `kb-explorer/vite.config.ts`: dev proxy `/api` → `KB_SERVER_URL ?? http://localhost:8091`.
  - Versions in `kb-server/build.gradle`: Spring Boot 4.1.0, Spring AI 2.0.0, Lucene 10.5.1, Java
    toolchain 25. kb-explorer: React 19, Vite 7, Tailwind 4, TanStack Query 5.
- Migration leftovers: README footer ("migrated from an earlier monorepo"), the `searchOrders`
  assertion in `scripts/compose-smoke-test.ps1` (line 91), and the matching "migrated from"
  exemption in `kb-server/src/test/java/io/kbserver/RepositoryNeutralityTest.java`.
- No `.github/` folder: no CI.
- **Closest example:** OMS `tools/docs-check` (SPEC-0117): `docs-check.mjs`, a JSON config,
  `test/docs-check.test.mjs` over a `test/fixtures/valid` tree and `test/repo.test.mjs` over the
  real repository. Its diagrams in `oms/.github/readme/*.svg` set the house style. Read:
  `specs/project.md`, `specs/policies/architecture-policies.md`, the three READMEs and
  `ARCHITECTURE.md`.

## Approach

### 1. Documentation check: `tools/docs-check/`

A Node ≥ 22 ES module with **no dependencies** (no `npm install` needed in CI):

```
tools/docs-check/
├── README.md                    # usage and rules, as in OMS
├── docs-check.mjs               # checkRepo(root, config), svgProblems(text), CLI
├── docs-check.config.json       # the rules for this repository
├── package.json                 # "test": "node --test test/*.test.mjs"; no dependencies
└── test/
    ├── docs-check.test.mjs      # rule tests over a copy of fixtures/valid with edits
    ├── repo.test.mjs            # checkRepo over this repository → 0 errors
    └── fixtures/valid/…         # a minimal tree that passes every rule
```

Copied from OMS and kept as is: `walk`, `globRe`, `stripCode`, `linksOf`, `resolveLink`,
`headingsOf`, `sectionText`, `svgProblems` and the `SECTIONS`, `SVG-COUNT`, `SVG-RULES`, `LINKS`,
`RETIRED` rules, the output format `ERROR <file> [<RULE>]: <message>` and exit codes 0/1/2. Dropped:
`settings.gradle` parsing, library READMEs, `PORT-CLASH`, `KB-COVERAGE`, `serverPort` (all need
js-yaml or describe OMS-only structure). Front matter `point_in_time` skipping is dropped with
js-yaml (no live doc here uses it).

Rules for this repository:

| Rule | Check |
|---|---|
| `MISSING` | the root README and each `components.modules` README exist |
| `SECTIONS` | required `##` sections, case-insensitive prefix match |
| `COMPONENT-LINKS` | the root README's `## Components` section links every module key of `specs/config.json` → `modules` |
| `SVG-COUNT` | at least `minSvg` repository-local `.svg` images |
| `SVG-RULES` | as OMS (well-formed, `viewBox`, no script/foreignObject/image/on…=/external href, background or dark styles) |
| `LINKS` | every relative link and image target in `linkChecked` files exists |
| `RETIRED` | no `retiredTerms` entry in `liveDocs` files |
| `TOOLS` | tool names in the `### MCP tools` table of `kb-server/README.md` (first cell, leading backticked identifier) equal the set of `@Tool(name = "…")` values in `kb-server/src/main/java/**/*.java`; each missing or extra name is one finding |
| `PORT` | for each `ports` entry, the first capture of `pattern` in `readme` equals the first capture of `sourcePattern` in `source`; a missing match is a finding |

`docs-check.config.json`:

```json
{
  "root": {
    "file": "README.md",
    "minSvg": 2,
    "sections": ["Overview", "Architecture", "Components", "Quick start", "Configuration", "MCP clients", "Development"]
  },
  "components": {
    "modules": ["kb-server", "kb-explorer"],
    "minSvg": 1,
    "sections": ["Purpose", "Architecture", "Core features", "Run", "Configuration"]
  },
  "linkChecked": ["README.md", "*/README.md", "tools/*/README.md", "specs/project.md", "examples/**/*.md"],
  "retiredTerms": ["oms-mcp-server", "oms-kb-explorer", "searchOrders", "monorepo", "migrated from", "ARCHITECTURE.md"],
  "liveDocs": ["README.md", "*/README.md", "specs/project.md", ".env.example", "docker-compose.yml", "scripts/**", "examples/**/*.md"],
  "tools": { "readme": "kb-server/README.md", "section": "MCP tools", "sources": "kb-server/src/main/java/**/*.java" },
  "ports": [
    { "readme": "kb-server/README.md", "pattern": "\\|\\s*HTTP port\\s*\\|\\s*`?(\\d+)", "source": "kb-server/src/main/resources/application.yml", "sourcePattern": "(?m)^server:\\s*\\n\\s+port:\\s*(\\d+)" },
    { "readme": "README.md", "pattern": "MCP endpoint[^|]*\\|\\s*http://localhost:(\\d+)", "source": "docker-compose.yml", "sourcePattern": "SERVER_PORT:-(\\d+)" },
    { "readme": "README.md", "pattern": "Web UI[^|]*\\|\\s*http://localhost:(\\d+)", "source": "docker-compose.yml", "sourcePattern": "UI_PORT:-(\\d+)" }
  ]
}
```

`(?m)` is not JavaScript syntax: the script reads a leading `(?m)` as the `m` flag. `tools/docs-check/`
itself is not in `liveDocs`, so its config and README may name the retired terms. `tools/*/README.md`
is link-checked.

`ARCHITECTURE.md` is a retired term so that AC-6's "no live document contains `ARCHITECTURE.md`" is
enforced by the same check.

### 2. Diagrams

Hand-written SVG in the OMS house style (start from `oms/.github/readme/oms-architecture.svg`): a
white, full-size background `<rect>` first, `role="img"` and an `aria-label`, `<title>`, arrowheads
as `<marker>` in `<defs>`, system font stack (`font-family="-apple-system, Segoe UI, Helvetica,
Arial, sans-serif"`), one palette: kb-server blue (`#1f6feb` stroke, `#ddf4ff` fill), kb-explorer
purple (`#8250df` / `#fbefff`), clients and agents grey (`#57606a` / `#f6f8fa`), storage and
repositories green (`#1a7f37` / `#dafbe1`), optional parts (Ollama, OTLP) dashed.

| File | Embedded by | Shows |
|---|---|---|
| `.github/readme/architecture.svg` | `README.md` | Agents (Claude Code, Copilot, Claude Desktop, Cursor) → MCP stdio / streamable HTTP `/mcp`; browser → kb-explorer (nginx :8097) → `/api` → kb-server :8091; inside kb-server: MCP layer, REST API, index, document repository; knowledge repositories on disk (read-only); Ollama :11434 optional; OTLP optional |
| `.github/readme/request-flow.svg` | `README.md` | Sequence: agent → `getKnowledgeBaseOverview` → `searchKnowledgeBase` (BM25 + vector → RRF → cited section hits) → `readKnowledgeBase(path, anchor)` → section text; and the kb-explorer path: UI → `GET /api/kb/search/hybrid` → same index |
| `kb-server/docs/images/kb-server-architecture.svg` | `kb-server/README.md` | Packages and their dependencies: `kb` (tools, resources, prompts) and `api` → `index` (KnowledgeIndexService, SectionChunker, EmbeddingService) → `docs` (DocumentRepository, MarkdownParser, ConceptLinks, ConceptRelations) → repositories; Ollama |
| `kb-server/docs/images/retrieval-pipeline.svg` | `kb-server/README.md` | Replaces the ASCII query pipeline: query → BM25 (body + title ×2) and vector (HNSW, query prefix) → RRF (k = 60) → de-duplicate by citation → top K |
| `kb-explorer/docs/images/kb-explorer-architecture.svg` | `kb-explorer/README.md` | `App.tsx` shell → components (TreeView, SearchBar, SearchResults, DocumentViewer, RelationsPanel, LinksPanel) → `okf/` pure logic → `services/api.ts` + TanStack Query → `/api/kb` (Vite proxy in dev, nginx in Docker) → kb-server |

`kb-server/docs/` remains as the image folder; only `ARCHITECTURE.md` is deleted.

### 3. README structure

**Root `README.md`**: title and a one-line tagline; badges row is not used (no published CI
status yet). Sections:

1. `## Overview`: what it is, the two components in two bullets, domain neutrality, sample repo.
2. `## Architecture`: `architecture.svg`, three sentences on what crosses the process boundary,
   then `### Request flow` with `request-flow.svg` and the citation contract.
3. `## Components`: table `| Component | What it is | Port |` linking `kb-server/` and
   `kb-explorer/` (and `tools/docs-check/` as a third row).
4. `## Quick start`: Docker Compose, the endpoint table (`MCP endpoint`, `REST API`, `Web UI`),
   Ollama note.
5. `## Configuration`: repositories (YAML and env), `.env` slots, front matter, relations, relation
   keys (content kept from today).
6. `## MCP clients`: Claude Code / VS Code snippets, tool list (all five), resources and prompts,
   link to kb-server README for stdio.
7. `## Development`: build/test table, smoke test, retrieval eval, docs check, spec workflow pointer
   (`specs/README.md`).

The migration footer is removed.

**`kb-server/README.md`**: tagline, `## At a glance` table (`HTTP port | 8091`, transports, runtime
versions), then:

1. `## Purpose`: thin adapter, source of truth on disk, agent-first design principles (from §1 and
   §9 of ARCHITECTURE.md).
2. `## Architecture`: `kb-server-architecture.svg`; `### Knowledge repositories`;
   `### How an agent uses it` (loop, citation contract, design choices); `### Retrieval engine`
   (section chunks, indexing, `retrieval-pipeline.svg` with RRF rationale, embeddings cache and
   degradation); `### MCP wiring`; `### Operational model and limits`; `### Code map`.
3. `## Core features`: `### MCP tools` table with all five tools (incl. `ping`);
   `### Relations`; `### Open Knowledge Format`; `### Resources and prompts`; `### REST API` table.
4. `## Run`: prerequisites, stdio scripts, HTTP profiles, Docker, MCP client registration.
5. `## Configuration`: full `application.yml` reference, embedding-model prefix table, profiles
   table, OTLP, environment-variable form.
6. `## Testing`: `./gradlew check`, retrieval eval (incl. `baseline`, `excludeFolders`), adding a
   tool.

**`kb-explorer/README.md`**: tagline, then `## Purpose`, `## Architecture`
(`kb-explorer-architecture.svg`, project structure tree, data flow), `## Core features` (today's
features list), `## Run` (dev server, Docker/nginx, commands table), `## Configuration`
(`KB_SERVER_URL`, `VITE_KB_API_URL`, CORS origins, design tokens), `## Testing`.

Every statement is checked against the code while writing (versions, ports, endpoints, parameters,
defaults). Mermaid is not used in the READMEs: diagrams are SVG.

### 4. Leftovers and links

- `scripts/compose-smoke-test.ps1`: drop the `tools/list contains no searchOrders` check. The
  tool-list loop that remains (today `searchKnowledgeBase`, `readKnowledgeBase`,
  `getKnowledgeBaseOverview`) gains `getRelatedKnowledge` and `ping`, so it asserts all five.
- `RepositoryNeutralityTest`: remove the `rootReadme`/"migrated from" exemption. The docs-check
  config must name `oms-mcp-server` and `oms-kb-explorer`, which match `\boms\b`, so the test skips
  exactly one more file, `tools/docs-check/docs-check.config.json`, added to `LOCAL_FILES`'s
  sibling set `NEUTRALITY_EXEMPT` with a comment saying why. Its Javadoc is updated.
- `specs/project.md`: no `ARCHITECTURE.md` reference today; add `tools/docs-check` under Tests and
  the README pointers stay. The oms consumer pointer stays (proposal decision).
- `.env.example`, `docker-compose.yml`: read and corrected only if a comment is wrong.

### 5. CI: `.github/workflows/docs.yml`

```yaml
name: docs
on:
  push:
  pull_request:
jobs:
  docs-check:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with: { node-version: '22' }
      - run: node tools/docs-check/docs-check.mjs
      - run: npm --prefix tools/docs-check test
```

Either step exiting non-zero fails the job.

### What-Changes → where

| Proposal bullet | Where |
|---|---|
| Root README rewritten + 2 SVG | `README.md`, `.github/readme/*.svg` |
| Component READMEs + SVG | `kb-server/README.md`, `kb-explorer/README.md`, `*/docs/images/*.svg` |
| ARCHITECTURE.md folded and deleted | `kb-server/README.md`; `git rm kb-server/docs/ARCHITECTURE.md` |
| Leftovers removed | README footer, `scripts/compose-smoke-test.ps1`, `RepositoryNeutralityTest` |
| Statements matched to code | the READMEs; `TOOLS` and `PORT` rules guard the checkable ones |
| Docs check + CI | `tools/docs-check/`, `.github/workflows/docs.yml` |

## Contract Changes

None — no MCP tool, parameter, `kb://` URI, citation format or REST response changes. Only
documentation, one test and a smoke-test assertion change.

## Data & Persistence

None — no stored data or file formats change.

## Events & Messaging

None — the server has no events or messaging.

## Domain, State & Orchestration

None — no runtime behaviour changes. The docs check's own "errors" are its findings, printed as
`ERROR <file> [<RULE>]: <message>`, exit 1; usage or unreadable config exits 2.

## Alternatives & Decisions

- **Decision: a smaller, dependency-free port of OMS docs-check, not a copy.** Alternatives: copy
  OMS `tools/docs-check` verbatim (rejected: its gradle, library, port-clash and KB-coverage rules
  describe the OMS repository, and it needs js-yaml, an npm install in CI); write the checks as a
  JUnit test in kb-server (rejected: documentation and SVGs are repository-wide, not kb-server's,
  and Node is already the repository's scripting runtime for kb-explorer and the spec CLI). No new
  dependency.
- **Decision: `TOOLS` and `PORT` rules check documentation against code.** Alternative: rely on
  review only (rejected: the current READMEs already miss `ping`, which is exactly the drift the
  goal names). The rules use regexes on source text, not a Java parser, which is enough for the
  `@Tool(name = "…")` form used everywhere.
- **Decision: fold ARCHITECTURE.md into `kb-server/README.md`, no separate docs pages.**
  Alternative: split into `kb-server/docs/*.md` (rejected: recreates two places to keep in step, the
  drift the goal removes).
- **Decision: CI runs the documentation check only.** Alternative: also `./gradlew check` and
  `npm test` jobs (rejected for this ticket: they cannot be proven green here without a GitHub run,
  the Gradle build pulls Spring milestones, and the telemetry tests need care in CI). Follow-up
  ticket.
- **Decision: hand-written SVG**, not Mermaid or exported drawings: GitHub renders it in both
  themes with a background rect, the check can validate it, and diffs stay reviewable.
- **Decision: exempt the docs-check config from `RepositoryNeutralityTest`**, rather than
  obfuscating the retired terms (e.g. building them from fragments): the exemption is one named
  file with a reason; obfuscation would hide what the check forbids.

- **Changed during implementation: the palette** follows the OMS diagrams' values (kb-server
  `#2563EB` on `#DBEAFE`, kb-explorer `#7C3AED` on `#EDE9FE`, clients `#334155` on `#F1F5F9`,
  repositories `#16A34A` on `#DCFCE7`) instead of the GitHub colours listed in Approach §2, so the
  two repositories' diagrams look alike. `tools/docs-check/README.md` records it. Also, the
  smoke-test tool loop now checks all five tools (Approach §4).

## Risks & Mitigations

- **Losing true content when deleting ARCHITECTURE.md.** Mitigation: the plan maps each of its
  nine sections to a destination section in `kb-server/README.md`; the verify stage checks the
  mapping (tools, relations, retrieval, embeddings, MCP wiring, configuration, REST, limits, eval,
  code map).
- **Stale facts copied over.** Mitigation: every fact listed in Context is re-read from the code
  while writing; `TOOLS` and `PORT` catch the checkable ones.
- **SVGs that look poor in GitHub's dark theme.** Mitigation: background rect enforced by
  `SVG-RULES`; rendered PNG previews (headless Chrome) attached in the ticket's `renders/` folder
  for the requester's visual review.
- **The neutrality test's new exemption hides a real OMS reference.** Mitigation: it exempts one
  file by exact path, whose content is a list of forbidden terms.
- **Regex rules are brittle against README wording changes.** Mitigation: the rules report a
  missing match as a finding (never silently pass), and the tool's README documents the expected
  shapes.

## Test Strategy

`node --test` tests live in `tools/docs-check/test/` (`npm --prefix tools/docs-check test`).

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | repository | `tools/docs-check/test/repo.test.mjs#"the repository passes docs-check"` + `docs-check.test.mjs#"missing root section is reported"`, `#"component not linked is reported"`, `#"too few SVGs is reported"` | Real repo: 0 findings, so root sections, component links and ≥ 2 SVG hold; fixtures prove each rule fires |
| AC-2 | repository | `repo.test.mjs#"the repository passes docs-check"` + `docs-check.test.mjs#"missing component README or section is reported"` | Both component READMEs have the five sections and ≥ 1 SVG |
| AC-3 | unit | `docs-check.test.mjs#"svg rules"` (script, foreignObject, image, on…=, external href, no viewBox, malformed, no background, dark-styles accepted) + `repo.test.mjs` | Every embedded SVG passes; each violation is reported |
| AC-4 | repository | `repo.test.mjs` + `docs-check.test.mjs#"broken links are reported with file and rule"` | All relative links resolve; anchors, URLs and code ignored |
| AC-5 | unit (CLI) | `docs-check.test.mjs#"exit code is 1 on findings and 0 when clean"`, `#"broken links are reported with file and rule"`, `#"svg with script is reported"`, `#"missing section is reported"` | Non-zero exit and `ERROR <file> [<RULE>]` output for each fixture |
| AC-6 | repository | `repo.test.mjs#"ARCHITECTURE.md is gone"` + `RETIRED` via `repo.test.mjs` | File absent; no live doc names `ARCHITECTURE.md` |
| AC-7 | repository | `repo.test.mjs` + `docs-check.test.mjs#"retired terms are reported"` | No retired term in live files; the rule fires on a fixture |
| AC-8 | repository | `repo.test.mjs` + `docs-check.test.mjs#"tool list must match @Tool names"`, `#"port must match source"` | README tool set = `@Tool` set; ports equal `application.yml` and `docker-compose.yml` |
| AC-9 | unit (JUnit) | `io.kbserver.RepositoryNeutralityTest#noOmsReferencesInRepository` via `./gradlew check` | Passes with the "migrated from" exemption removed |
| AC-10 | repository | `repo.test.mjs#"CI workflow runs docs-check"` + AC-5 tests | `.github/workflows/docs.yml` triggers on push and pull_request and runs both `docs-check.mjs` and the test; a violation exits 1 |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Migration note and `searchOrders` check removed; `RepositoryNeutralityTest` loses its "migrated from" exemption; its one new exemption is the docs-check config that forbids the old names. Diagrams and READMEs use generic and sample-repository names. |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path-taking entry point changes. The READMEs keep stating that repositories are mounted read-only. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | No tool, URI or REST change; the docs now list `ping`, which already exists. |
| P-04 | Retrieval changes are measured | n/a | Indexing, chunking and ranking are untouched. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | docs-check fixture tests written before the rules; the repository test is written before the READMEs and fails until they are rewritten; AC-9 by the existing JUnit test. |
| P-06 | Simplicity and dependencies | comply | No new library: the docs check uses Node built-ins only (decision above); one GitHub Actions workflow using `actions/checkout` and `actions/setup-node` (decision above). |
| P-07 | Observability and errors | n/a | No kb-server code changes besides one test. |
| P-08 | Documentation follows behaviour | comply | This ticket is the documentation; `TOOLS` and `PORT` keep it tied to the code from now on. Consumer note: links to `kb-server/docs/ARCHITECTURE.md` from other repositories must move to `kb-server/README.md` (follow-up). |

## Knowledge Base Updates

- `README.md`, `kb-server/README.md`, `kb-explorer/README.md`: rewritten (above).
- `kb-server/docs/ARCHITECTURE.md`: deleted after folding.
- `tools/docs-check/README.md`: new.
- `specs/project.md`: a line under Tests for the docs check; "Where to read first" no longer
  implies a separate architecture document.
- There is no knowledge-base bundle in this repository; `examples/sample-knowledge` is sample data
  and is unchanged except for broken links, if the check finds any.
