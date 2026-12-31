# Tasks — KS-0022: Expand, zoom and export diagrams in kb-explorer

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
> - [ ] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.omslab.core…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Zoom arithmetic as pure functions (AC-2)
  - files: kb-explorer/src/okf/zoom.ts, kb-explorer/src/okf/zoom.test.ts
  - verify: `cd kb-explorer && node --test src/okf/zoom.test.ts` passes
- [x] **T-2** The source of a diagram for a file: text labels, no formatting tags (AC-7)
  - files: kb-explorer/src/okf/diagrams.ts, kb-explorer/src/okf/diagrams.test.ts
  - verify: `cd kb-explorer && node --test src/okf/diagrams.test.ts` passes
- [x] **T-3** Turn a drawn SVG into a standalone file and save it (AC-7)
  - files: kb-explorer/src/utils/diagramFile.ts, kb-explorer/src/utils/diagramFile.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/utils/diagramFile.test.tsx` passes
- [x] **T-4** The dialog with zoom, pan and keys (AC-2, AC-3)
  - files: kb-explorer/src/components/DiagramDialog.tsx, kb-explorer/src/components/DiagramDialog.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/DiagramDialog.test.tsx` passes
- [x] **T-5** Expand and download buttons, double click, focus on closing and the export error in `MermaidDiagram` (AC-1, AC-4, AC-6, AC-7, AC-8)
  - files: kb-explorer/src/components/MermaidDiagram.tsx, kb-explorer/src/components/MermaidDiagram.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/MermaidDiagram.test.tsx` passes
- [x] **T-6** One frame around a diagram, in documents and chat (AC-9)
  - files: kb-explorer/src/components/CodeBlock.tsx, kb-explorer/src/components/DocumentViewer.tsx, kb-explorer/src/components/ChatPanel.tsx, kb-explorer/src/components/DocumentViewer.test.tsx, kb-explorer/src/components/ChatPanel.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/DocumentViewer.test.tsx src/components/ChatPanel.test.tsx` passes
- [x] **T-7** Tests of the dialog in the app: it stays open while an answer streams, unfinished diagrams have no buttons, `/` and Back (AC-4, AC-5, AC-6)
  - files: kb-explorer/src/components/ChatPanel.test.tsx, kb-explorer/src/App.test.tsx
  - verify: `cd kb-explorer && npm test && npm run lint && npx tsc -b` passes
- [x] **T-8** Update the kb-explorer README and its architecture picture
  - files: kb-explorer/README.md, kb-explorer/docs/images/kb-explorer-architecture.svg
  - verify: `node tools/docs-check/docs-check.mjs` exits 0, and the picture is looked at
- [x] **T-9** Check with the real Mermaid in a browser, with stubbed answers (AC-1, AC-2, AC-3, AC-4, AC-5, AC-7, AC-8, AC-9)
  - files: none
  - verify: headless Chrome with the production build: pane size and fit for the 17 oms diagrams; wheel, drag, link, `Esc`, focus and scroll position in document and chat; the 17 diagrams, a flowchart with line breaks, a sequence and a state diagram are downloaded, parse as XML, open as an image and have the page's labels; nothing of an evil diagram in the dialog or the file
- [x] **T-10** Run the policy check
  - files: none
  - verify: `node specs/tools/spec.mjs check` exits 0
- [x] **T-11** The file is made from the SVG that the page shows: each HTML label becomes SVG text where the browser shows it, with its colour, font, background and decoration; labels with more than text, a drawing without a size and invalid XML are refused (AC-7, AC-8)
  - files: kb-explorer/src/utils/diagramFile.ts, kb-explorer/src/utils/diagramFile.test.tsx
  - verify: `cd kb-explorer && npx vitest run src/utils/diagramFile.test.tsx` passes
- [x] **T-12** Download passes the page's SVG element, at the diagram and from the dialog, and nothing is drawn again; the first attempt's `fileSource` goes with its tests (AC-7, AC-8)
  - files: kb-explorer/src/components/MermaidDiagram.tsx, kb-explorer/src/components/MermaidDiagram.test.tsx, kb-explorer/src/okf/diagrams.ts, kb-explorer/src/okf/diagrams.test.ts
  - verify: `cd kb-explorer && npm test && npm run lint && npx tsc -b` passes, and `git diff --stat src/okf/diagrams.ts src/okf/diagrams.test.ts` is empty
- [x] **T-13** Correct what the README says about the downloaded file (AC-7)
  - files: kb-explorer/README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-14** Compare page and file in a browser, and repeat the check of T-9 (AC-1, AC-2, AC-3, AC-4, AC-5, AC-7, AC-8, AC-9)
  - files: none
  - verify: headless Chrome with the production build: the files of the 17 oms diagrams and of 44 of 19 types parse as XML, open as an image, have no `foreignObject` and, with the pictures aligned, show the same as the page, or are refused with a message; every difference above 2 % is looked at; the checks of T-9 pass
- [x] **T-15** Run the policy check
  - files: none
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

<!-- Optional: sequencing constraints, tasks added during implementation and why. -->

- T-1 to T-10 carried out the first approved design. The code review showed that its export is wrong, the design was
  reopened and approved again, and T-11 to T-15 replace the export. T-2 and the export part of T-3, T-5, T-8 and T-9 are
  superseded by them; zoom, dialog and the single frame stay.
