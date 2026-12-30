# Tasks — KS-0020: Give chat the full centre pane in kb-explorer

> **Stage 3 of 3 — the executable plan.** The implement stage works top to bottom and ticks each
> box only when its `verify:` check passes. Keep tasks small (one focused change, about one
> red→green cycle) and in dependency order:
>
> 1. Contracts (oms-contracts) and regeneration
> 2. Migration (new Liquibase changelog)
> 3. Behaviour, one task per AC or slice: write the failing test, implement, make it green
> 4. Wiring: API, messaging, configuration
> 5. Observability (logs, metrics)
> 6. Knowledge base and docs
> 7. Last task: `Run the policy check` with verify: `node specs/tools/spec.mjs check` exits 0. The
>    full `spec verify` run comes at the verify stage, after the reviews
>
> Format, which the gate parses:
>
> ```
> - [x] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.omslab.core…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Switch the centre pane between document and chat; every other way to open something leaves the chat (AC-1, AC-2, AC-3, AC-6)
  - files: kb-explorer/src/App.tsx, kb-explorer/src/components/ChatPanel.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/ChatPanel.test.tsx src/App.test.tsx` passes
- [x] **T-2** Lay the chat out at document width, name the open document, and read the status only while the chat is shown; prove that switching loses nothing (AC-7, AC-8, AC-9)
  - files: kb-explorer/src/components/ChatPanel.tsx, kb-explorer/src/components/ChatPanel.test.tsx, kb-explorer/src/App.tsx, kb-explorer/src/index.css
  - verify: `cd kb-explorer && npx vitest run src/components/ChatPanel.test.tsx` passes
- [x] **T-3** Find citations of known documents in answers, as pure functions (AC-4, AC-5)
  - files: kb-explorer/src/okf/citations.ts, kb-explorer/src/okf/citations.test.ts
  - verify: `cd kb-explorer && node --test src/okf/citations.test.ts` passes
- [x] **T-4** Make citations in answers open their document, at the anchor also the second time (AC-4, AC-5)
  - files: kb-explorer/src/components/ChatPanel.tsx, kb-explorer/src/components/ChatPanel.test.tsx, kb-explorer/src/components/DocumentViewer.tsx, kb-explorer/src/App.tsx, kb-explorer/src/okf/links.ts, kb-explorer/src/okf/links.test.ts
  - verify: `cd kb-explorer && npm test && npm run lint && npx tsc -b` passes
- [x] **T-5** Update the READMEs and the architecture diagram
  - files: kb-explorer/README.md, kb-explorer/docs/images/kb-explorer-architecture.svg, README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-6** Check width, scrolling and citations in a real browser with a stubbed chat answer (AC-1, AC-4, AC-7)
  - files: none
  - verify: headless Chrome: the chat is wider than 384 px, the conversation keeps its scroll position after a round trip, and a citation scrolls to its section twice
- [x] **T-7** Run the policy check
  - files: none
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

- T-4 also changes `App.test.tsx` "one relations request per document": it gave the page 40 ms to render
  before the document's body arrived, and failed on a cold start or a busy machine, also on the code before
  this ticket. The body now waits until the test releases it. The assertions are the same.
- T-4: the answer's link component reads the known documents and `onSelectDoc` from a small React context
  instead of a memoised renderer. The lint rule `react-hooks/refs` refuses the ref that the memo needed.
