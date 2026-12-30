# Tasks — KS-0021: Render Mermaid diagrams in kb-explorer chat answers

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

- [x] **T-1** Move the code renderer of documents into a shared `CodeBlock`, after tests that pin today's behaviour (AC-6)
  - files: kb-explorer/src/components/CodeBlock.tsx, kb-explorer/src/components/DocumentViewer.tsx, kb-explorer/src/components/DocumentViewer.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/DocumentViewer.test.tsx` passes before and after the move
- [x] **T-2** Show the error and the source of a diagram that cannot be drawn, draw a valid one after it, and set the Mermaid options (AC-5, AC-8)
  - files: kb-explorer/src/components/MermaidDiagram.tsx, kb-explorer/src/components/MermaidDiagram.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/MermaidDiagram.test.tsx` passes
- [x] **T-3** Turn open `mermaid` blocks into plain code, as pure functions (AC-2)
  - files: kb-explorer/src/okf/diagrams.ts, kb-explorer/src/okf/diagrams.test.ts
  - verify: `cd kb-explorer && node --test src/okf/diagrams.test.ts` passes
- [x] **T-4** Draw diagrams and highlight code in chat answers, once per block, and stay at the end when a diagram appears (AC-1, AC-2, AC-3, AC-4, AC-5, AC-6, AC-7, AC-9)
  - files: kb-explorer/src/components/ChatPanel.tsx, kb-explorer/src/components/ChatPanel.test.tsx
  - verify: `cd kb-explorer && npm test && npm run lint && npx tsc -b` passes
- [x] **T-5** Update the kb-explorer README
  - files: kb-explorer/README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-6** Check with the real Mermaid in a browser, with stubbed answers, and draw the oms diagrams again (AC-1, AC-5, AC-8, AC-9)
  - files: none
  - verify: headless Chrome: a diagram in an answer is drawn with a visible size, also when it finishes while the document is shown; a broken one leaves nothing in `body`; no script, handler or `javascript:` link; the end stays in view; 17 of 17 oms diagrams are drawn
- [x] **T-7** Run the policy check
  - files: none
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

<!-- Optional: sequencing constraints, tasks added during implementation and why. -->
