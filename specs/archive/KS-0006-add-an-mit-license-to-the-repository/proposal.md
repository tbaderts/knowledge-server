# Proposal — KS-0006: Add an MIT license to the repository

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

The ticket Goal asks for licensing information in the oms, knowledge-server and developer-cockpit
repositories, using a very open, permissive licence such as MIT. Each repository has its own spec
workflow: the developer cockpit has DC-0005 (proposal approved), oms has SPEC-0122, and this ticket
covers knowledge-server.

Today knowledge-server has no `LICENSE` file, the README says nothing about licensing, and
`kb-explorer/package.json` and `tools/docs-check/package.json` have no `license` field. Without a
licence, default copyright applies: nobody else may legally use, copy, modify or redistribute the
code, even though the repository is public on GitHub. GitHub also shows "No license" in the
repository sidebar, which discourages reuse of a server that is meant to be general-purpose.

## What Changes

- A root `LICENSE` file with the standard MIT License text and the copyright line
  `Copyright (c) 2026 Toni Badertscher`, the same holder and year as DC-0005.
- The root README gets a `## License` section that names MIT and links `LICENSE`.
- `kb-explorer/package.json` and `tools/docs-check/package.json` get `"license": "MIT"`.
- The documentation check (`tools/docs-check`, KS-0005) checks that `LICENSE` exists with the MIT
  text, and that the README has a `## License` section linking it, so the licence cannot silently
  disappear. CI already runs that check.
- No runtime behaviour, API or data changes. Nothing is **BREAKING**.

## Scope

### In scope

- The `LICENSE` file, the README section and the two `package.json` `license` fields.
- The documentation check rule for the licence, with tests.

### Out of scope

- oms and developer-cockpit: their own tickets (SPEC-0122, DC-0005).
- Licence headers in source files: MIT needs none, and the root `LICENSE` covers the repository.
- `kb-server/build.gradle`: the project publishes no artifact, so there is no POM licence to set.
- Third-party notices for dependencies bundled into the Docker images (see Open Questions).
- `examples/sample-knowledge`: it is part of the repository and covered by the same licence; it
  gets no separate notice.

## Acceptance Criteria

- **AC-1** — Given the repository, when the documentation check reads the root `LICENSE` file, then
  its text equals the standard MIT License text with `Copyright (c) 2026 Toni Badertscher` as the
  copyright line, apart from line endings and trailing whitespace.
- **AC-2** — Given `kb-explorer/package.json` and `tools/docs-check/package.json`, when each is
  parsed as JSON, then its `license` field is exactly `MIT`.
- **AC-3** — Given the root README, when the documentation check runs on the repository, then it
  finds a `## License` section that links to `LICENSE`, and exits 0.
- **AC-4** — Given a fixture repository with no `LICENSE` file, with a `LICENSE` whose text differs
  from the MIT text, or whose README has no `## License` section, when the documentation check runs,
  then it exits 1 and its output names the file and the rule.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-explorer (`package.json` only); repository root (`LICENSE`, README); `tools/docs-check`. kb-server: none. |
| Contracts (OpenAPI / Avro) | none |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none at runtime. Anyone may now reuse the code under MIT. |
| Knowledge base | Root `README.md` (License section); `tools/docs-check/README.md` (the new rule). |

## Open Questions

- [resolved] Which licence? → MIT, as the Goal asks ("a very open, permissive license such as
  MIT").
- [resolved] Who is the copyright holder, and which year? → assumption: Toni Badertscher (the ticket
  owner and the only commit author in the history), year 2026, the same as DC-0005 so that the
  three repositories match. Easy to change before release; say so at approval if it should be an
  organisation or a year range.
- [resolved] Do oms and developer-cockpit belong in this ticket? → No: each repository has its own
  spec workflow and ticket (SPEC-0122, DC-0005) with the same licence and holder.
- [deferred] Third-party notices for dependencies bundled into the Docker images → safe to defer:
  the repository distributes source, all direct dependencies are under permissive licences (Apache
  2.0, MIT), and the MIT licence of this repository's own code does not depend on them.
