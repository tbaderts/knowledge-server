# Proposal — KS-0022: Expand, zoom and export diagrams in kb-explorer

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Goal (ticket.md): diagrams in kb-explorer are "hard to read"; expand and zoom them, and optionally export
them as SVG.

kb-explorer shrinks each diagram to the width of the text, about 780 px. Measured in headless Chrome on
2026-12-30 with the 17 diagrams of the oms knowledge base, in a 1440 px wide window:

| Shown at | Diagrams |
|---|---|
| Under 50 % of their natural size | 4 (the smallest at 32 %) |
| 50 to 75 % | 8 |
| 76 to 99 % | 3 |
| 100 % | 2 |

At a third of its size, text of 16 px becomes about 5 px high. The only way to read it is the browser's own
zoom, which enlarges the whole page and does not widen the text column by much. Chat answers have had
diagrams since KS-0021, with the same limit.

The developer cockpit already has an answer to this: a button that opens the diagram in a large dialog, with
zoom and panning (`MermaidZoomDialog.tsx`).

Export is not simple either. The only button today copies the Mermaid source. The SVG in the page does not
work as a file: labels with a line break are not valid XML, and most text is embedded HTML, which many
drawing tools do not show.

## What Changes

- **Expand:** each drawn diagram, in documents and in chat answers, gets an "Expand diagram" button. A double
  click on the diagram does the same. It opens the diagram in a dialog that fills almost the whole window.
- **Zoom and pan** in the dialog: buttons, the mouse wheel and the keys `+`, `-` and `0` (fit), and dragging
  to move. This follows the cockpit, so both tools work the same way.
- **Export (optional in the goal):** a "Download as SVG" button at the diagram and in the dialog saves a file
  that works on its own, with plain text instead of embedded HTML.
- **One frame:** a diagram has a single frame instead of the double one it has today, which also gives it
  more width.

No API or server change.

## Scope

### In scope

- The dialog with zoom and pan, the SVG download and the single frame, for Mermaid diagrams in documents and
  chat answers.
- Tests, and the kb-explorer README.

### Out of scope

- Other formats: PNG, PDF, or copying an image to the clipboard.
- Zooming the diagram in place, without the dialog.
- Images and tables. Only Mermaid diagrams are covered.
- Pinch zoom on touch screens; the buttons work there.
- Changing the size of diagrams in the text, apart from the frame.
- Sharing code with the cockpit, which is a separate repository with other UI components.

## Acceptance Criteria

- **AC-1** — Given a drawn diagram in a document or a chat answer, when the user presses "Expand diagram" or
  double-clicks the diagram, then a modal dialog shows it completely, fitted to a pane of at least 90 % of the
  window's width and 80 % of its height.
- **AC-2** — Given the dialog, when the user zooms with the buttons, the wheel or `+` and `-`, then the diagram
  changes its size between 20 % and 1000 % of the fitted size and the level is shown; with the wheel the point
  under the cursor stays in place; `0` and "Fit to window" restore the fitted view.
- **AC-3** — Given the dialog, when the user drags the diagram, then it moves with the pointer; and when the
  drag starts on a link of the diagram, then the link does not open, while a plain click on it opens a new
  tab.
- **AC-4** — Given the dialog, when the user presses `Esc` or "Close", then it closes, the focus is on the
  "Expand diagram" button again, and the view and its scroll position are unchanged; and while it is open, `/`
  does not move the focus to the search.
- **AC-5** — Given the dialog shows a diagram of a chat answer that is still streaming, when more text arrives,
  then the dialog stays open and keeps its zoom and position.
- **AC-6** — Given a diagram that is unfinished or cannot be drawn, when it is shown, then it has no "Expand
  diagram" and no "Download as SVG" button.
- **AC-7** — Given a drawn diagram, when the user presses "Download as SVG", then the browser saves an `.svg`
  file that is well-formed XML, has a width and height in pixels, contains all labels as SVG text without
  embedded HTML, and has the background of the page's diagram. This holds for flowcharts whose labels have
  line breaks, sequence diagrams and state diagrams.
- **AC-8** — Given a diagram with a script, an event handler or a `javascript:` link, when it is expanded or
  downloaded, then neither the dialog nor the file contains them.
- **AC-9** — Given a drawn diagram in a document or a chat answer, when it is shown, then exactly one frame is
  around it.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-explorer; docs-check through `impacts` |
| Contracts (OpenAPI / Avro) | None; the REST API and the MCP tools are unchanged |
| Data (tables, migrations) | None |
| Events / Kafka topics | None |
| Consumers (oms-ui, downstream) | None |
| Knowledge base | `kb-explorer/README.md`: diagrams in Documents and Chat. Follow-up in the oms repository: `oms-knowledge-base/tools/kb-explorer.md` |

## Open Questions

- [resolved] Is the optional export included? → assumption: yes, it needs only a second drawing of the
  diagram. **Reviewer: if it should wait, AC-7 and the export part of AC-6 and AC-8 can go without touching
  the rest.**
- [resolved] Which colours does the exported file have? → assumption: those of the page, dark with its
  background, so that the file looks like what the user saw. **Reviewer: say so if a light version for
  documents and slides would be more useful; it is a different theme for the same drawing.**
- [resolved] Zoom in a dialog or in place? → assumption: in a dialog, as in the cockpit. In place, the wheel
  would compete with scrolling the page, and the width would stay limited.
- [resolved] Is the double frame part of this ticket? → assumption: yes. It is a follow-up of KS-0021, in the
  same component, and costs width.
