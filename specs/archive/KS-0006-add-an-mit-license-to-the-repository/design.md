# Design — KS-0006: Add an MIT license to the repository

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- No licence anywhere: no `LICENSE` file, no README mention, no `license` field in
  `kb-explorer/package.json` (private package) or `tools/docs-check/package.json`.
  `kb-explorer/package-lock.json` mirrors the root package's fields in `packages[""]`.
- The documentation check from KS-0005 (`tools/docs-check/docs-check.mjs`, config
  `docs-check.config.json`, tests over `test/fixtures/valid`, `test/repo.test.mjs` over the real
  repository) runs in CI (`.github/workflows/docs.yml`).
- **Closest example:** the sibling ticket DC-0005 in the developer-cockpit repository (same goal,
  design written): `LICENSE`, `package.json` `license`, a README `## License` section, and its
  docs-check gains `sectionLinks` and `required` config keys. This design follows it, so the three
  repositories' checks are configured the same way, and adds the MIT text comparison this ticket's
  AC-1 asks for.
- Read: `specs/project.md`, `specs/policies/architecture-policies.md`, `tools/docs-check/README.md`.

## Approach

1. **`LICENSE`** at the repository root: the standard MIT text (as published by
   choosealicense.com and SPDX, the text GitHub detects), copyright line `Copyright (c) 2026 Toni Badertscher`, LF line
   endings.
2. **`kb-explorer/package.json`**: `"license": "MIT"` after `"version"`; the same field in
   `package-lock.json` → `packages[""]`, edited directly (no dependency change, so no `npm install`).
   **`tools/docs-check/package.json`**: `"license": "MIT"` after `"description"`.
3. **Root `README.md`**: a last section
   ```markdown
   ## License

   [MIT](LICENSE) © 2026 Toni Badertscher. You may use, copy, modify and distribute the code,
   provided the copyright notice and the licence text stay in copies.
   ```
4. **Documentation check** (`tools/docs-check`):
   - `docs-check.config.json`: add `"License"` to `root.sections`; add
     `root.sectionLinks: { "License": "LICENSE" }`; add
     `license: { "file": "LICENSE", "spdx": "MIT", "copyright": "Copyright (c) 2026 Toni Badertscher" }`.
   - `docs-check.mjs`:
     - `sectionLinks` (as DC-0005): for each entry, a present section must contain a link that
       resolves to the file, else `SECTIONS` (`the "## License" section does not link LICENSE`).
       A missing section is already `SECTIONS`; a link to a missing file is `LINKS`.
     - new rule `LICENSE`: the file must exist (`LICENSE does not exist`), and its text, normalised
       (CRLF → LF, trailing whitespace per line removed, leading and trailing blank lines removed),
       must equal the MIT template with `<copyright>` replaced by `license.copyright`
       (`LICENSE differs from the MIT text at line N`). `spdx` other than `MIT` is a configuration
       error (exit 2). The template is a constant in the script.
     - header comment and `tools/docs-check/README.md` rule table updated.
   - Valid fixture: `README.md` gets a `## License` section linking `LICENSE`; a fixture `LICENSE`
     with a fixture holder; the fixture config gains the same keys.
5. **`repo.test.mjs`**: a test that both `package.json` files parse and have `license === "MIT"`.

| What Changes (proposal) | Where |
|---|---|
| `LICENSE` with MIT text | `LICENSE` |
| README section | `README.md` |
| `license` fields | `kb-explorer/package.json`, `kb-explorer/package-lock.json`, `tools/docs-check/package.json` |
| Check for the licence | `tools/docs-check/docs-check.mjs`, config, fixture, tests, README |

## Contract Changes

None — no tool, resource or REST change.

## Data & Persistence

None — no stored data.

## Events & Messaging

None — the server has no events.

## Domain, State & Orchestration

None — no runtime behaviour changes. The new `LICENSE` rule reports `ERROR <file> [LICENSE]: <message>` and exit 1, like the other rules.

## Alternatives & Decisions

- **Decision: compare the full MIT text in docs-check**, rather than only checking that `LICENSE`
  exists (as DC-0005 does). AC-1 asks for the exact text, and an edited licence would otherwise pass
  unnoticed. Rejected: checking only for the word "MIT" (too weak); fetching the text from SPDX at
  check time (network in CI, P-06).
- **Decision: the template lives in the script as a constant** rather than a separate file, so the
  check has one source and no file to keep in step. The copyright line comes from the config, so a
  holder or year change is a config edit.
- **Decision: follow DC-0005's `sectionLinks` shape** so the three repositories' docs-check configs
  read alike. No new dependency.
- **Decision: edit `package-lock.json` directly** for the one field rather than run
  `npm install --package-lock-only`, which would contact the registry and could rewrite other
  entries.

## Risks & Mitigations

- **Git line-ending conversion on Windows** (CRLF in the working copy): the comparison normalises
  line endings and trailing whitespace.
- **A typo in the licence text**: the text is copied from the OSI publication and the test fixture
  uses the same template, so the script, fixture and real file agree; GitHub's licence detection on
  the pushed repository is a manual confirmation (not an AC).

## Test Strategy

Tests run with `npm --prefix tools/docs-check test` (`node --test`).

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | repository | `repo.test.mjs#"the repository passes docs-check"` + `docs-check.test.mjs#"license text must equal the MIT text"` | The real `LICENSE` passes the `LICENSE` rule; the rule accepts CRLF and trailing spaces and rejects a changed word or copyright line |
| AC-2 | repository | `repo.test.mjs#"package.json files declare MIT"` | Both files parse and `license === "MIT"` |
| AC-3 | repository | `repo.test.mjs#"the repository passes docs-check"` + `docs-check.test.mjs#"license section must link LICENSE"` | The README has `## License` linking `LICENSE`; check exits 0 |
| AC-4 | unit (CLI) | `docs-check.test.mjs#"missing or changed LICENSE fails the CLI"`, `#"license section must link LICENSE"` | Missing `LICENSE`, changed text, missing section and a section without the link each give exit 1 and `ERROR <file> [<RULE>]` |

## Policy Compliance

<!-- For every policy in specs/policies/architecture-policies.md: Status is `comply`, `n/a` or
     `exception`. For comply, say *how* briefly. n/a and exception need a justification. Any
     exception forces human approval of this design. -->

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | The licence names the copyright holder, not a knowledge repository; `RepositoryNeutralityTest` keeps passing. |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path-taking entry point changes. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No tool, resource or REST change. |
| P-04 | Retrieval changes are measured | n/a | Retrieval untouched. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Fixture tests and the repository tests are written before the rule and the files, and fail first. |
| P-06 | Simplicity and dependencies | comply | No new dependency; the template is a constant; no network access. |
| P-07 | Observability and errors | n/a | No kb-server code changes. |
| P-08 | Documentation follows behaviour | comply | Root README License section; `tools/docs-check/README.md` documents the new rule. |

## Knowledge Base Updates

- Root `README.md`: new `## License` section.
- `tools/docs-check/README.md`: the `LICENSE` rule and the `sectionLinks` key.
