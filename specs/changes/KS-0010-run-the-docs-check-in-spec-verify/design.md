# Design — KS-0010: Run the docs check in spec verify

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- **How `spec verify` runs checks** (`specs/tools/spec.mjs`):
  - `cmdVerify` takes `verifyModules(t)`: the ticket's modules plus each one's `impacts`.
  - For each module it runs every `verify` command in the module's `cwd` with `shell: true`, logs
    to `evidence/<module>-<n>.log`, and records module, command and exit code in
    `evidence/last-run.json`.
  - Any non-zero exit makes `result: fail` and exit 1. The verify gate refuses failing evidence,
    and evidence that does not cover every module.
- **The evidence fingerprint** hashes the files of each module's folders (`moduleFolders`: the
  name and the `cwd`).
- **Today, `specs/config.json`** has only two modules, kb-server (`./gradlew check`) and
  kb-explorer (`npm test`), neither with `impacts`.
- **docs-check:**
  - `tools/docs-check/docs-check.mjs` takes `--root`;
  - `npm test` in `tools/docs-check` runs `node --test "test/*.test.mjs"`: the rule tests over
    fixtures, and `test/repo.test.mjs` on the real repository;
  - both pass from `tools/docs-check` on Windows (0 errors, 24/24 tests; checked 2026-12-11).
- **The `COMPONENT-LINKS` rule** (`docs-check.mjs`, root README block) reads the module names of
  `specs/config.json` and requires a link to `<name>` or `<name>/…` in `## Components`. The root
  README links `tools/docs-check/` there.
- **Closest examples:**
  - `test/repo.test.mjs` "CI workflow runs docs-check": it pins a configuration file;
  - `test/docs-check.test.mjs` "component not linked is reported": the fixture pattern.

## Approach

### 1. `COMPONENT-LINKS` accepts the module's `cwd` (AC-4)

- In `docs-check.mjs`, read `Object.entries(modules)`. A module's folders are its name, plus its
  `cwd` when the `cwd` is set, normalised with `path.posix.normalize`, without a leading `./` or a
  trailing `/`, and neither `.` nor outside the repository (`..`).
- The module passes when some link in `## Components` equals one of its folders or starts with
  `<folder>/`.
- The finding names both folders: "the Components section does not link docs-check/ or
  tools/docs-check/". A module without a `cwd`, or with `cwd` equal to its name, gets the old
  message.
- Fixture tests in `test/docs-check.test.mjs` (the valid fixture's `specs/config.json` stays as it
  is):
  - a module `tooling` with `cwd: tools/tooling`, linked as `tools/tooling/`: no finding;
  - linked neither way: a finding naming `tooling`;
  - `cwd: ./tools/tooling/` normalises the same;
  - the existing `comp-a` tests stay unchanged (a module without a separate `cwd`).

### 2. Pin the configuration (AC-1)

- `test/repo.test.mjs` gets `specConfigProblems(cfg)`, which returns a list of messages:
  - the `docs-check` module is missing;
  - its `cwd` is not `tools/docs-check`;
  - its `verify` is not exactly `["node docs-check.mjs --root ../..", "npm test"]`;
  - `kb-server` or `kb-explorer` does not list `docs-check` in `impacts`.
- Tests:
  - "spec verify runs docs-check": `specConfigProblems(real specs/config.json)` is empty;
  - "each missing piece of the docs-check wiring is reported": starting from the expected
    configuration, five removals each give their message, so the check cannot pass vacuously.

### 3. `specs/config.json` (applied by a human)

At the implement stage, after T-2, the agent runs `spec block` naming this change. Then a human
replaces `"modules"` with:

```json
  "modules": {
    "kb-server": {
      "cwd": "kb-server",
      "verify": [
        "./gradlew check"
      ],
      "impacts": [
        "docs-check"
      ]
    },
    "kb-explorer": {
      "cwd": "kb-explorer",
      "verify": [
        "npm test"
      ],
      "impacts": [
        "docs-check"
      ]
    },
    "docs-check": {
      "cwd": "tools/docs-check",
      "verify": [
        "node docs-check.mjs --root ../..",
        "npm test"
      ]
    }
  },
```

The `hooks` and every other key stay as they are.

### 4. Documentation (AC-5)

- `specs/project.md` Documentation bullet: "`spec verify` runs it too, as module `docs-check`,
  which kb-server and kb-explorer list in `impacts`".
- Root README Development, "Documentation check" bullet: "CI runs it on every push and pull
  request, and `spec verify` runs it for every kb-server or kb-explorer ticket."
- `tools/docs-check/README.md`:
  - the Usage paragraph says the same;
  - the `COMPONENT-LINKS` table row says "links every module (`<name>/` or its `cwd` folder)".

### Run order, as `spec verify` will execute it

```mermaid
sequenceDiagram
  participant V as spec verify KS-0010
  V->>kb-server: ./gradlew check
  V->>tools/docs-check: node docs-check.mjs --root ../..
  V->>tools/docs-check: npm test
  V->>V: evidence/last-run.json (modules: kb-server, docs-check)
```

## Contract Changes

None. No MCP tool, resource or REST change.

## Data & Persistence

None.

## Events & Messaging

None.

## Domain, State & Orchestration

None. Only the spec workflow configuration and the docs-check tool change.

## Alternatives & Decisions

- **Decision: one module `docs-check`, pulled in by `impacts`** (assumption recorded in the
  proposal). Rejected:
  - adding the commands to kb-server's own `verify`, which would run them in `kb-server/` and
    hide them under the wrong module;
  - asking tickets to list `docs-check` in their modules, which is easy to forget.
- **Decision: `cwd: tools/docs-check` with `--root ../..`**, not `cwd: .`. With `.`, the module's
  folder would be the whole repository, and the `COMPONENT-LINKS` rule would accept any link.
  Rejected: a `cwd` of `.` with commands prefixed `npm --prefix`. It would also make every
  ticket's evidence stale on any change anywhere.
- **Decision: `COMPONENT-LINKS` accepts the `cwd`.** The README links the code where it lives.
  Rejected:
  - renaming the module `tools/docs-check`: `spec verify` would then write
    `evidence/tools/docs-check-1.log` into a folder that does not exist;
  - excluding the module from the rule: it should stay documented.
- **Decision: pin the wiring in the docs-check repository test**, so the docs-check tests guard
  their own place in `spec verify` (as they already do for CI).
- **No new dependency.**

## Risks & Mitigations

- **The human edit is wrong or forgotten.** Mitigation: T-1's repository test fails until
  `specs/config.json` matches the design exactly, and `spec status` shows "verified with kb-server,
  docs-check".
- **`npm test` through `shell: true` behaves differently on Linux and macOS.** Mitigation: it is a
  plain npm script, and `.github/workflows/docs.yml` already runs the same tests on ubuntu (with
  `--prefix`).
- **Every kb-server or kb-explorer ticket now fails on unrelated documentation errors.** This is
  intended (P-08), and the failure names the file and rule. CI already blocks such errors on push,
  so `main` stays clean.
- **The fingerprint gap** (root README edits do not stale the evidence) is deferred in the proposal.
- **Tickets that already have evidence** (found in the review): their evidence was recorded
  without `docs-check`, so after the `impacts` edit their verify gate fails with "evidence does not
  cover module(s) docs-check". `spec ci` re-checks the gates of every unarchived done ticket, so it
  exits 1 until those tickets are archived (`spec archive`; archived tickets take no part in
  `spec ci`) or re-verified. Mitigation: this is the requester's decision, because it touches other
  tickets, one of them another session's. It is recorded as a follow-up, and not done in this
  ticket.

## Test Strategy

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | repository test | `tools/docs-check/test/repo.test.mjs#spec verify runs docs-check`, `#each missing piece of the docs-check wiring is reported` | real `specs/config.json` has the `docs-check` module (`cwd`, both commands) in kb-server's and kb-explorer's `impacts`; each of five removals is reported |
| AC-2 | system (`spec verify`) | `spec verify KS-0010` → `evidence/last-run.json` | `modules` includes `docs-check`; the commands `node docs-check.mjs --root ../..` and `npm test` with module `docs-check` and exit code 0 |
| AC-3 | system (injected failure) | `spec verify KS-0010` with a broken relative link added to `kb-server/README.md`, then removed; output saved as `docs-failure-run.log` | docs-check exits 1, `result: fail`, `spec verify` exits 1; the repeated run is green |
| AC-4 | unit (fixtures) | `tools/docs-check/test/docs-check.test.mjs#component linked by its cwd folder passes`, `#component linked by neither name nor cwd is reported`, plus the existing `#component not linked is reported` | a `cwd` link passes, including `./…/` normalisation; neither link gives a finding naming the module; no-`cwd` behaviour unchanged |
| AC-5 | docs + suites | `node tools/docs-check/docs-check.mjs`; the `spec verify` commands (kb-server `./gradlew check`, docs-check); `npm test` in kb-explorer run by hand | 0 errors; all pass; the three documents state that `spec verify` runs the check |

## Policy Compliance

<!-- For every policy in specs/policies/architecture-policies.md: Status is `comply`, `n/a` or
     `exception`. For comply, say *how* briefly. n/a and exception need a justification. Any
     exception forces human approval of this design. -->

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | n/a | No kb-server code change; the repository test reads only this repository's own configuration. |
| P-02 | Knowledge repositories are read-only and confined | n/a | No repository access changes. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No MCP tool, resource or REST change. |
| P-04 | Retrieval changes are measured | n/a | No retrieval change. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | The `COMPONENT-LINKS` fixture tests and the configuration tests are written first and fail; AC-2/AC-3 are proven by real `spec verify` runs. |
| P-06 | Simplicity and dependencies | comply | No new dependency; reuses the existing `impacts` mechanism and npm script. |
| P-07 | Observability and errors | n/a | No runtime behaviour change; docs-check findings already name file and rule. |
| P-08 | Documentation follows behaviour | comply | This ticket makes P-08 enforced by `spec verify`; `specs/project.md`, the root README and the docs-check README are updated. |

## Knowledge Base Updates

- `specs/project.md`: Documentation bullet.
- `README.md`: Development, the "Documentation check" bullet.
- `tools/docs-check/README.md`: Usage, and the `COMPONENT-LINKS` rule row.
