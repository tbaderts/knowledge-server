# Proposal — KS-0007: Move test fixtures to the sample domain

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

The ticket Goal is a follow-up of KS-0005, whose independent review found that the tests of both
modules still use order and trading examples from the repository kb-server was split out of. P-01
says examples and tests use the sample repository (`examples/sample-knowledge`, a fictional lending
library). Today:

- **kb-server tests** (`DocumentRepositoryTest`, `FrontMatterTest`, `OkfMetadataTest`,
  `MarkdownAnchorsTest`, `SectionChunkerTest`, `KnowledgeIndexServiceTest`, `KnowledgeBaseToolsTest`)
  build documents titled "Order Capture" and "Order Lifecycle", with states such as `PartiallyFilled`
  and `PendingCancel`, a "downstream venue", tags `[orders]` and sources `repo:order-service/…`.
- **kb-explorer tests and fixtures** (`App.test.tsx`, `okf/fixtures.ts`, `okf/header.test.ts`,
  `okf/search.test.ts`, `okf/searchSession.test.ts`, `okf/sidebar.test.ts`,
  `services/api.test.ts`, `components/DocumentViewer.test.tsx`, `utils/frontMatter.test.ts`) use
  "Order Lifecycle", "Order Capture", "Execution Processing", the states `NEW, LIVE, FILLED`, and
  queries such as `orders` and `fills`.
- **kb-explorer link and style tests** (`okf/links.test.ts`, `theme/styleRules.test.ts`) use
  `order-capture`, `order-state`, `repo:order-service/…` and `#order-states`.
- **Production code comments** use the same examples: the `SectionChunk` Javadoc breadcrumb
  (`domain-model.md > Order > State Transitions`) and a comment in `kb-explorer/src/okf/links.ts`.
- **`cockpit.yaml`** cites the ticket id SPEC-0086 of the other repository.

`RepositoryNeutralityTest` passes on all of this, because it only looks for the old project's name.
Doing nothing leaves a general-purpose server whose tests read like an order-management system. That
confuses contributors and contradicts P-01.

## What Changes

- The fixtures of the tests listed above use the lending-library domain of the sample repository
  instead. Examples: "Order Lifecycle" becomes "Loan Lifecycle", "Order Capture" becomes "Loan
  Checkout", `PartiallyFilled` becomes `Overdue`, `orders` becomes `loans`, and
  `repo:order-service/…` becomes `repo:loan-service/…`.
- Each test keeps what it asserts. Only the domain words change: the same structure (headings,
  front matter keys, tags, aliases, CamelCase identifiers, term frequencies) is kept, so the same
  behaviour is exercised.
- The two production code comments use the sample domain.
- `cockpit.yaml` no longer cites a ticket id of another repository.
- `RepositoryNeutralityTest` gains a second check: a list of order and trading identifiers must not
  appear anywhere it scans. This keeps them from coming back.
- No runtime behaviour, MCP tool, REST response or configuration changes. Nothing is **BREAKING**.

## Scope

### In scope

- Test sources and test resources of kb-server and kb-explorer, and the two production comments.
- `cockpit.yaml` (its header comment).
- `RepositoryNeutralityTest`: the new vocabulary check and its own unit test.

### Out of scope

- Generic OKF vocabulary that is not trading-specific: the types `Capability`, `Requirement`,
  `Specification`, ids such as `FR-001` and `maturity`. They belong to the Open Knowledge Format,
  not to the old domain.
- English uses of "order" that do not refer to trade orders ("in configuration order", "queue
  order", CSS `border`, SVG `fill`).
- The spec workflow: the folder `specs/` (archived and closed tickets are historical records; the
  engine is installed from the other repository) and the engine's skills in
  `.claude/skills/spec-*/`, which the engine installs unchanged in every repository (the
  spec-propose hint gives `SPEC-0003` as an example id). They are excluded from the scan, as `specs/`
  already is.
- The sample repository's content and the retrieval golden set: they already use the lending
  library.

## Acceptance Criteria

- **AC-1** — Given the repository after this change, when `RepositoryNeutralityTest` scans it (the
  same files as today: everything except `specs/`, the local `.env`, build output and the docs-check
  config, and now also except the spec engine's shared skills `.claude/skills/spec-*/SKILL.md`), then
  it finds none of the trading identifiers. The list is at least `Order Capture`,
  `Order Lifecycle`, `Order State`, `Order Entity`, `order-capture`, `order-lifecycle`,
  `order-state`, `order-states`, `order-service`, `Execution Processing`, `execution-processing`,
  `PartiallyFilled`, `PendingCancel`, `FILLED`, `venue`, `orders` and `SPEC-<4 digits>`, matched as
  whole words and case-insensitively, except `FILLED`, which is matched in upper case only.
- **AC-2** — Given the vocabulary check, when its matcher is applied to sample lines, then it flags
  each identifier of AC-1, and it does not flag `in configuration order`, `Queue order`,
  `border-border`, `fill="none"`, `searchOrders`, `KS-0005` or
  `org.springframework.ai.tool.execution`. A unit test proves both.
- **AC-3** — Given the changed tests, when `./gradlew check` runs in kb-server and `npm test` runs in
  kb-explorer, then both pass, and each module reports at least as many tests as before the change:
  225 kb-server tests (JUnit reports in `build/test-results/test`), and 76 `node:test` plus 31
  Vitest tests in kb-explorer.
- **AC-4** — Given each changed test file, when its assertions are compared with the version before
  the change, then every assertion is still there, with only domain words and the values derived
  from them changed (anchors, slugs, counts that follow from the same text). The verify stage checks
  this per file in the diff, and the reviewer confirms it.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server (tests, one Javadoc comment), kb-explorer (tests and fixtures, one code comment); `cockpit.yaml` |
| Contracts (OpenAPI / Avro) | none |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none |
| Knowledge base | none. The READMEs already use the sample repository (KS-0005). `specs/project.md` gains a line about the new check. |

## Open Questions

- [resolved] Which sample words replace which trading words? → assumption: the sample repository's
  own vocabulary: loans (`Loan Lifecycle`, states `ACTIVE`, `OVERDUE`, `RETURNED`), catalogue,
  membership, reservations and late fees. New capabilities that the sample does not have, such as
  "Loan Checkout", "Returns Processing" and "Inter-library Loans", are invented in that domain. The
  mapping is fixed in the design. Reversible.
- [resolved] Should the vocabulary check be a new test class or part of `RepositoryNeutralityTest`?
  → assumption: part of it, as a second test method with the same file walk. The design may split it
  if that is clearer. Reversible.
- [resolved] AC-4 is checked by reading the diff, not by a tool. → Acceptable: a test cannot judge
  whether another test got weaker. The test counts (AC-3) and the independent review back it up.
- [resolved] The engine's shared skills would fail AC-1 (`SPEC-0003` example in
  `.claude/skills/spec-propose/SKILL.md`), found while implementing T-1. → They are excluded like
  `specs/`: editing them would be undone by the next engine refresh. This amendment reopened the
  proposal.
