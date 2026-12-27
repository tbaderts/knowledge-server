# Proposal — KS-0005: Overhaul knowledge-server documentation

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

The ticket Goal asks for the cleanup the OMS documentation got in OMS SPEC-0117: a professional root
README with SVG diagrams, a README per component with a common structure and a diagram, the content
of `kb-server/docs/ARCHITECTURE.md` folded into those READMEs, removal of outdated and migration
leftovers, and a structural documentation check in CI. Today:

- **Root `README.md`** (143 lines) is what GitHub visitors see first. It has no picture at all: no
  architecture and no request flow. It ends with a note that the components "were migrated from an
  earlier monorepo", which only makes sense to someone who knew the OMS repository.
- **Component READMEs** follow no common structure. `kb-server/README.md` (167 lines) has no
  architecture section and sends readers to `docs/ARCHITECTURE.md` three times.
  `kb-explorer/README.md` (75 lines) has no architecture or configuration section. Neither has a
  diagram.
- **`kb-server/docs/ARCHITECTURE.md`** (457 lines) is a second, longer description of the same
  server. It must be kept in step by hand (KS-0001 … KS-0004 each had to touch it), so it drifts.
- **Leftovers from the move out of the OMS repository:** the README migration note, the
  `searchOrders` check in `scripts/compose-smoke-test.ps1`, and the matching "migrated from"
  exemption in `RepositoryNeutralityTest`.
- **No CI at all:** the repository has no `.github/workflows`, so neither the tests nor any
  documentation rule run on a push or pull request.

Doing nothing means a weak first impression on GitHub, two descriptions of the server that keep
drifting apart, and broken links or stale facts that nobody notices until a reader trips over them.

## What Changes

- The root `README.md` is rewritten with a clear structure (overview, architecture, components,
  quick start, configuration, MCP clients, development) and embeds at least two SVG diagrams
  committed to the repository: the system architecture and the request flow (an agent's search
  and read through MCP, and kb-explorer's REST calls, down to the index and the repositories).
- `kb-server/README.md` and `kb-explorer/README.md` are rewritten to one structure: purpose,
  architecture, core features, run, configuration. Each embeds at least one SVG diagram.
- What is still true in `kb-server/docs/ARCHITECTURE.md` (retrieval engine, chunking, RRF,
  embeddings cache, MCP wiring, configuration reference, REST API, operational limits, code map)
  moves into `kb-server/README.md`. `kb-server/docs/ARCHITECTURE.md` is deleted, and every link to it
  is re-pointed.
- Migration leftovers are removed: the README migration note, the `searchOrders` check in the
  Compose smoke test, and the now-unused "migrated from" exemption in `RepositoryNeutralityTest`.
- Statements that no longer match the code are corrected (tool names and parameters, ports,
  profiles, configuration keys and defaults, commands).
- A documentation check script enforces the structural rules below, with a test, and a new GitHub
  Actions workflow runs it on every push and pull request.
- No runtime behaviour, MCP tool, REST endpoint or configuration changes. Nothing is **BREAKING**.

## Scope

### In scope

- `README.md`, `kb-server/README.md`, `kb-explorer/README.md` and the SVG diagrams they embed,
  committed as hand-written SVG source.
- Deleting `kb-server/docs/ARCHITECTURE.md` after folding in its content.
- Outdated or migration wording in `specs/project.md`, `.env.example`, `docker-compose.yml`
  comments, `scripts/compose-smoke-test.ps1` and `examples/sample-knowledge/` (the sample's own
  content is fictional and stays as it is).
- `RepositoryNeutralityTest`: drop the "migrated from" exemption once the note is gone.
- A documentation check (script, configuration, test) and a GitHub Actions workflow that runs it.

### Out of scope

- `specs/README.md`, `specs/tools/`, `specs/templates/` and the `.claude/skills` of the spec
  workflow: they are installed from the oms repository and refreshed there.
- Archived and closed spec tickets (`specs/archive/`, `specs/changes/KS-0001` … `KS-0004`): they are
  historical records.
- The local, git-ignored `.env`.
- Code, contract, configuration or behaviour changes. Where a document is wrong because the code is
  wrong, a follow-up ticket is raised instead.
- Running the Gradle and npm test suites in CI. The workflow is created for the documentation
  check; adding build jobs is a follow-up (see Open Questions).
- The MIT licence (KS-0006).
- Raster screenshots and animated media.

## Acceptance Criteria

- **AC-1** — Given the repository after this change, when the documentation check runs on the root
  `README.md`, then it finds the sections overview, architecture, components, quick start,
  configuration, MCP clients and development; the components section links `kb-server/` and
  `kb-explorer/` (every module in `specs/config.json` → `modules`); the README embeds at least two
  repository-local `.svg` files; and the check exits 0.
- **AC-2** — Given `kb-server/README.md` and `kb-explorer/README.md`, when the documentation check
  runs on them, then each has the sections purpose, architecture, core features, run and
  configuration, and embeds at least one repository-local `.svg`.
- **AC-3** — Given any `.svg` embedded by the READMEs above, when the documentation check reads it,
  then it is well-formed XML whose root `<svg>` has a `viewBox`; it has no `<script>`,
  `<foreignObject>`, `<image>`, `on…=` handler or non-fragment `href`; and it is legible in GitHub's
  light and dark themes (an opaque full-size background `<rect>` as the first drawn element, or
  `prefers-color-scheme: dark` styles).
- **AC-4** — Given the three READMEs, `specs/project.md` and `examples/sample-knowledge/**/*.md`,
  when the documentation check resolves every relative link and image path, then every target
  exists.
- **AC-5** — Given a fixture README with a broken link, a fixture SVG containing `<script>`, and a
  fixture README missing a required section, when the documentation check runs on each, then it
  exits non-zero and its output names the file and the rule. An automated test proves each case.
- **AC-6** — Given the repository after this change, when it is listed, then
  `kb-server/docs/ARCHITECTURE.md` does not exist, and no live document (the three READMEs,
  `specs/project.md`) contains `ARCHITECTURE.md`.
- **AC-7** — Given live files (the three READMEs, `specs/project.md`, `.env.example`,
  `docker-compose.yml`, `scripts/`), when the documentation check searches them for retired terms,
  then it finds none. The terms are at least `oms-mcp-server`, `oms-kb-explorer`, `searchOrders`,
  `monorepo` and `migrated from`.
- **AC-8** — Given the READMEs and the code, when the documentation check compares them, then:
  - the set of MCP tool names that `kb-server/README.md` lists equals the set of `@Tool(name = …)`
    values in `kb-server/src/main/java`;
  - the HTTP port that `kb-server/README.md` states equals `server.port` in
    `kb-server/src/main/resources/application.yml`;
  - the web UI port that the root README states equals the default host port of the kb-explorer
    service in `docker-compose.yml`.
- **AC-9** — Given the documentation after this change, when `./gradlew check` runs in kb-server,
  then `RepositoryNeutralityTest` passes without the "migrated from" exemption.
- **AC-10** — Given a push or pull request on GitHub, when CI runs, then a workflow job runs the
  documentation check and its test, and a violation fails the job. Verified by the workflow file
  naming the check and by the check's non-zero exit on a violation (AC-5).

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server, kb-explorer (documentation and one test only); new `tools/docs-check`; new `.github/workflows` |
| Contracts (OpenAPI / Avro) | none. MCP tools, `kb://` URIs and REST responses unchanged. |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none at runtime. Links into `kb-server/docs/ARCHITECTURE.md` from other repositories (the oms `tools/knowledge-server.md` page, if it has one) stop resolving: noted as a follow-up. |
| Knowledge base | `README.md`, `kb-server/README.md`, `kb-explorer/README.md` rewritten; `kb-server/docs/ARCHITECTURE.md` deleted; `specs/project.md` updated. |

## Open Questions

- [resolved] Where does the documentation check live, and in which language? → assumption: a Node
  script under `tools/docs-check/`, modelled on OMS `tools/docs-check` (Node is already needed for
  kb-explorer and the spec CLI). Whether to copy it or write a smaller one is a design decision.
- [resolved] The repository has no CI. Should the new workflow also build and test kb-server and
  kb-explorer? → assumption: the workflow this ticket adds runs the documentation check only; the
  design may add the existing `./gradlew check` and `npm test` as separate jobs if cheap, otherwise a
  follow-up ticket. Reversible either way.
- [resolved] Where do the SVGs live, and how are they made? → assumption: hand-written SVG in the
  house style of the OMS README diagrams (white background, markers for arrows, no external fonts or
  links), under `.github/readme/` for the root README and `<component>/docs/images/` for the
  component READMEs; fixed in the design.
- [resolved] "Professional look" cannot be fully tested automatically. → assumption: the ACs check
  structure, validity, theme legibility and consistency with the code. The requester judges the
  visual quality when reviewing the verification, and rendered previews of each diagram are
  attached as evidence.
- [resolved] Does `specs/project.md`'s pointer to how the oms repository uses the server count as
  an OMS leftover? → assumption: no. It names a consumer as context for agents, which P-01 allows
  outside kb-server and kb-explorer. It is reworded only if it is wrong, and it loses its
  `ARCHITECTURE.md` reference if any.
- [resolved] Deleting `ARCHITECTURE.md` makes `kb-server/README.md` long. → assumption: acceptable;
  the in-depth part goes under the README's architecture section with a table of contents. Splitting
  it into separate `docs/` pages again would recreate the drift the goal removes.
