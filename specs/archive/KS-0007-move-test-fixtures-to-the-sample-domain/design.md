# Design — KS-0007: Move test fixtures to the sample domain

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- Baseline before any change (2026-12-11, `./gradlew cleanTest test` and `npm test`): kb-server
  has **225** JUnit tests in 39 report files, 0 failures. kb-explorer has **76** `node:test` and **31**
  Vitest tests. The per-class counts are repeated in verification.md.
- Files with trading fixtures:
  - kb-server (`src/test/java/io/kbserver/…`): `docs/DocumentRepositoryTest`,
    `docs/FrontMatterTest`, `docs/OkfMetadataTest`, `docs/MarkdownAnchorsTest`,
    `index/SectionChunkerTest`, `index/KnowledgeIndexServiceTest`, `kb/KnowledgeBaseToolsTest`.
  - kb-explorer (`src/…`): `App.test.tsx`, `okf/fixtures.ts`, `okf/header.test.ts`,
    `okf/search.test.ts`, `okf/searchSession.test.ts`, `okf/sidebar.test.ts`,
    `okf/links.test.ts`, `services/api.test.ts`, `theme/styleRules.test.ts`,
    `components/DocumentViewer.test.tsx`, `utils/frontMatter.test.ts`.
  - Production comments: `kb-server/src/main/java/io/kbserver/index/SectionChunk.java` (Javadoc
    breadcrumb example) and `kb-explorer/src/okf/links.ts` (doc comment).
  - `cockpit.yaml` line 1 cites SPEC-0086.
- `RepositoryNeutralityTest` walks the whole repository except `specs/`, `.env`, build output, the
  docs-check config and itself. It flags `\boms\b`, `acme` and the old package names.
- **Closest example:** the existing scan in `RepositoryNeutralityTest`. The sample vocabulary comes
  from `examples/sample-knowledge/concepts/loan-lifecycle.md` (states `ACTIVE`, `OVERDUE`,
  `RETURNED`, `LOST`) and the other concept pages (catalogue, membership, reservations, late fees,
  renewals).

## Approach

### 1. One word mapping, applied everywhere

| Trading term | Lending-library term |
|---|---|
| Order Lifecycle, `order-lifecycle` | Loan Lifecycle, `loan-lifecycle` |
| Order Capture, `order-capture` | Loan Checkout, `loan-checkout` |
| Execution Processing, `execution-processing` | Book Returns, `book-returns` |
| Execution (`domain/model/execution.md`), query `execution`, variable `execution` | Checkout (`domain/model/checkout.md`), query `checkout`, variable `checkout` |
| Quotes (planned capability) | Self-service Kiosks (`self-service-kiosks.md`) |
| Order State(s), `order-state(s)`, Order Entity, Order (breadcrumb) | Loan State(s), `loan-state(s)`, Loan Entity, Loan |
| States `NEW, LIVE, FILLED`; `New`, `PartiallyFilled`, `Filled`, `Cancelled`, `Rejected` | `ACTIVE, OVERDUE, RETURNED`; `Active`, `Overdue`, `Returned`, `Lost`, `WrittenOff` |
| Table rows `NEW \| accept \| LIVE`, `LIVE \| fill \| FILLED`; struck-out `WORKING`; tasks `accepted`, `filled` | `ACTIVE \| expire \| OVERDUE`, `OVERDUE \| return \| RETURNED`; `ON_LOAN`; `checked out`, `returned` |
| "Cancellation", "A cancel request … PendingCancel … downstream venue … Cancelled", query `cancel an order PendingCancel` | "Renewal", "A renewal request … PendingRenewal … lending branch … Renewed", query `renew a loan PendingRenewal` |
| `orders` (tags, queries, repeated BM25 text), "Taking orders in.", "Taking a new client order into the system.", "Accept new orders", "Creates orders." | `loans`, "Lending copies out.", "Lending a copy to a member.", "Check out a copy", "Creates loans." |
| `repo:order-service/…` | `repo:loan-service/…` |
| query `fills`; tag `fix` (the FIX protocol) | query `renewals`; tag `fees` |
| `order-acceptance.md`, `/domain/order.md`, `order-query.md`, `` `OrderCreateCmd` `` (links tests) | `loan-request.md`, `/domain/loan.md`, `loan-query.md`, `` `LoanCreateCmd` `` |
| `Order State & Cancel State` → `order-state--cancel-state` | `Loan State & Renewal State` → `loan-state--renewal-state` |
| `FR-001-accept-new-orders.md`, `BigQuery dataset sales.orders` | `FR-001-check-out-a-copy.md`, `BigQuery dataset lending.loans` |
| `'#order-states'` (style rule sample) | `'#loan-states'` |
| "3. Order Entity Specification" → slug `3-order-entity-specification` | "3. Loan Entity Specification" → `3-loan-entity-specification` |

Rules that keep each test's meaning:

- **Same shape.** Each replacement keeps the structure the test depends on.
  - One word becomes one word where a word count or a term frequency matters: `orders` becomes
    `loans`, both plural, both stemmed to one token.
  - CamelCase stays CamelCase (`PendingCancel` becomes `PendingRenewal`), so identifier tokenisation
    is still exercised.
  - Front matter keys, headings and their levels, aliases and paths keep their positions.
- **Derived values follow.** Anchors (`#order-states` → `#loan-states`, `#cancellation` →
  `#renewal`), slugs, and the expected excerpts and breadcrumbs change with the text they come
  from.
- **Sort order is kept.** Where a test asserts an order by title, the new names sort as the old
  ones did: `Book Returns` < `Loan Checkout` < `Self-service Kiosks`, like `Execution Processing` <
  `Order Capture` < `Quotes`, and `Checkout` < `Loan Lifecycle`, like `Execution` < `Order
  Lifecycle`. The expected lists then keep their order and only their words change.
- **Nothing else changes.**
  - No assertion is removed or loosened.
  - No test is added or removed, except the new neutrality check (section 2).
  - No production behaviour changes.

Generic words stay:
- "order" as plain English (`in configuration order`, `The order of the steps`);
- `border`, and `fill` in SVG and CSS;
- OKF types (`Capability`, `Requirement`, `Specification`), ids (`FR-001`) and `maturity`.

### 2. A vocabulary check in `RepositoryNeutralityTest`

- Two patterns next to `FORBIDDEN`:
  ```java
  /** Identifiers of the trading domain the old fixtures used; the sample is a lending library. */
  private static final Pattern TRADING = Pattern.compile(
          "(?i)\\b(order[ -](capture|lifecycle|states?|entity|service)|execution[ -]processing"
          + "|partiallyfilled|pendingcancel|venues?|orders)\\b");
  /** Upper-case state names and ticket ids of the other repository. */
  private static final Pattern TRADING_EXACT = Pattern.compile("\\bFILLED\\b|\\bSPEC-\\d{4}\\b");
  ```
- The walk also skips the spec engine's shared skills, `.claude/skills/spec-*/SKILL.md` (constant
  `SPEC_ENGINE_SKILLS`, matched on the folder prefix `.claude/skills/spec-`), as the amended AC-1
  says. The engine installs them unchanged in every repository, so they are skipped for the same
  reason as `specs/`.
- `scan` adds a finding for a match of either pattern, as it does for `FORBIDDEN`. The finding
  names the file, the line and the text. A package-private static `findings(String line)` returns
  the matched words, and both the scan and the new unit test use it. The existing test method and
  file walk stay. The failure message becomes "Trading-domain or foreign references found".
- A new test method, `vocabularyCheckFlagsTradingTermsOnly`, applies `findings` to the AC-2
  samples. Each listed identifier must be flagged. These must not be: `in configuration order`,
  `Queue order`, `border-border`, `fill="none"`, `searchOrders`, `KS-0005` and
  `org.springframework.ai.tool.execution`.

This adds one test to kb-server, so the expected count becomes **226**.

### 3. Comments and `cockpit.yaml`

- `SectionChunk.java` Javadoc: `"domain-model.md > Loan > State Transitions"`.
- `links.ts` comment: `sample/capabilities/loan-checkout.md`.
- `cockpit.yaml` line 1: `# Developer Cockpit project file for the knowledge-server repository.`

| What Changes (proposal) | Where |
|---|---|
| Fixtures use the sample domain | the 18 test files listed in Context |
| Assertions kept | same files; checked per file in verification |
| Comments | `SectionChunk.java`, `links.ts` |
| `cockpit.yaml` | line 1 |
| Shared engine skills excluded (amended AC-1) | `RepositoryNeutralityTest` file walk |
| Vocabulary check | `RepositoryNeutralityTest` |

## Contract Changes

None — no tool, resource or REST change. One Javadoc comment and one TypeScript comment change.

## Data & Persistence

None — nothing is stored.

## Events & Messaging

None — the server has no events.

## Domain, State & Orchestration

None — only test fixtures and comments change.

## Alternatives & Decisions

- **Decision: extend `RepositoryNeutralityTest`** instead of adding a new class. It already walks
  the right files with the right exclusions, and P-01 names it as the guard. Rejected alternatives:
  - a separate test class with a copy of the walk: two scans to keep in step;
  - a docs-check rule: docs-check covers documentation, and this is test code.
- **Decision: forbid a list of identifiers, not every use of "order".** Rejected: forbidding the
  word "order" would flag legitimate English and CSS (`border`) and force awkward wording.
- **Decision: use the sample's vocabulary, inventing only where the sample has no counterpart.**
  Rejected: neutral placeholders such as "foo" or "widget" everywhere. The sample domain reads
  naturally. Several tests already use "widget" fixtures, and those stay as they are.
- No new dependency.

## Risks & Mitigations

- **A test is silently weakened during the renaming.** Mitigation:
  - mechanical, word-for-word replacement;
  - per-class test counts compared with the baseline;
  - every changed assertion line reviewed in the diff (AC-4) and by the independent reviewer.
- **A ranking-sensitive test changes outcome** (BM25 term frequencies, ties, title boosts).
  Mitigation: one-token replacements with the same counts. If a ranking assertion still flips, the
  fixture text is adjusted to restore the original ranking, never the assertion, and the change is
  recorded in Notes.
- **The new pattern flags legitimate text elsewhere** (READMEs, the sample, tools). Mitigation: the
  AC-2 negative samples, and a full run of the test over the repository before ticking.

## Test Strategy

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | unit (repository scan) | `io.kbserver.RepositoryNeutralityTest#noOmsReferencesInRepository` | No `TRADING`, `TRADING_EXACT` or `FORBIDDEN` match in the scanned files |
| AC-2 | unit | `io.kbserver.RepositoryNeutralityTest#vocabularyCheckFlagsTradingTermsOnly` | Each listed identifier is flagged; the seven legitimate samples are not |
| AC-3 | suite | `./gradlew check` (JUnit XML in `build/test-results/test`) and kb-explorer `npm test` | Both pass. kb-server has 226 tests (225 + 1 new) and each class has at least its baseline count; kb-explorer has at least 76 + 31 |
| AC-4 | review | every changed test file in `git diff` | Each assertion is still present; only domain words and the values derived from them changed |

## Policy Compliance

<!-- For every policy in specs/policies/architecture-policies.md: Status is `comply`, `n/a` or
     `exception`. For comply, say *how* briefly. n/a and exception need a justification. Any
     exception forces human approval of this design. -->

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | This ticket's goal; enforced by the new vocabulary check in `RepositoryNeutralityTest`. |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path-taking entry point changes. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No tool, resource or REST change. |
| P-04 | Retrieval changes are measured | n/a | No retrieval change. Ranking tests keep their outcomes with equivalent fixtures, and `RetrievalEvalTest` runs unchanged on the sample. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | The vocabulary check is written first and fails on today's fixtures. The fixtures then change until it passes, with every existing test still green. |
| P-06 | Simplicity and dependencies | comply | No dependency. The smallest change: words only. |
| P-07 | Observability and errors | n/a | No production code change besides two comments. |
| P-08 | Documentation follows behaviour | comply | `specs/project.md` → Tests notes that `RepositoryNeutralityTest` also guards the fixture vocabulary. |

## Knowledge Base Updates

- `specs/project.md`: one sentence under Tests about the vocabulary check.
