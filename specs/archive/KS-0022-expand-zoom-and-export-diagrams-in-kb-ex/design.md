# Design — KS-0022: Expand, zoom and export diagrams in kb-explorer

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- `kb-explorer/src/components/MermaidDiagram.tsx` draws a chart (strict security level, theme from the design
  tokens) and puts the SVG into a bordered box as wide as the text. It keeps the SVG in state as one object, so
  that a streaming answer does not write it into the page again. It has one button, "Copy diagram source".
- `kb-explorer/src/components/CodeBlock.tsx` is the `code` renderer of react-markdown for documents
  (`DocumentViewer.tsx`) and chat answers (`ChatPanel.tsx`). react-markdown wraps it in a `pre`, which has a
  frame of its own in `src/index.css`. That is the second frame around a diagram.
- `kb-explorer/src/okf/diagrams.ts` turns an unfinished diagram of a streaming answer into plain code, so
  `MermaidDiagram` only ever gets complete charts.
- `kb-explorer/src/App.tsx` keeps both views mounted and hides one with `hidden`. It listens on `window` for `/`
  (focus the search) and `popstate` (show the document of the URL).

**Closest example:** `MermaidZoomDialog.tsx` in the developer cockpit, for the limits, steps, keys and the
arithmetic of the zoom. It is copied in idea, not shared: the cockpit has a dialog library, kb-explorer has none.

**Measured in headless Chrome with Mermaid 11.17** on 2026-12-30, with the 17 diagrams of the oms knowledge base and,
for the export, 44 more of 19 diagram types:

| Question | Result |
|---|---|
| Does the SVG of the page work as a file? | No. A flowchart label with a line break is not valid XML, and labels are embedded HTML (`foreignObject`) |
| Drawn again with Mermaid's text labels (`htmlLabels: false`)? | Valid, but often not the same diagram: `>` is lost ("n > 3" becomes "n 3"), titles of coloured groups and of journey sections are invisible, mind map labels are outside their shapes, bold is lost |
| The page's drawing, with each HTML label replaced by SVG text where the browser shows it? | A prototype converted all 17 and 43 of the 44; the other one is a formula, which it refused. In the 10 compared side by side, 9 look the same as the page, with bold, colours and line breaks; one missed the yellow of a `<mark>`, a mistake in the prototype. By pixels, 16 of the 17 differ by at most 2 %; the larger differences that were looked at come from rounding positions, so the final check needs a comparison that aligns the pictures |
| Native `<dialog>`? | `Esc` closes it and returns the focus. If its pane becomes `hidden` while it is open, the whole page is blocked |

## Approach

```mermaid
flowchart LR
  MD["DocumentViewer / ChatPanel"] --> CB["CodeBlock, CodeFrame"]
  CB --> D["MermaidDiagram<br/>state: drawing, expanded, export error"]
  D --> DD["DiagramDialog<br/>zoom, pan, keys"]
  DD --> Z["okf/zoom.ts"]
  D --> F["utils/diagramFile.ts"]
```

**1. `src/okf/zoom.ts` (new, pure).** `View { scale, x, y }`, `FIT = {scale: 1, x: 0, y: 0}`, `MIN_SCALE = 0.2`,
`MAX_SCALE = 10`, `STEP = 1.25`, and `zoomAt(view, scale, px, py)`: limits the scale and moves the view so that the
point (px, py) of the pane stays in place (`x = px - (px - view.x) * next / view.scale`, the same for y).

**2. `src/components/DiagramDialog.tsx` (new).** Props: `html: {__html: string}`, `onLinkClick`, `onDownload`,
`downloadError?: string`, `onClose`.

- A native `<dialog aria-label="Diagram">`, opened with `showModal()` in an effect; its `close` event calls
  `onClose`. Size `96vw` × `94vh`, `m-auto` (Tailwind's reset removes the browser's centring). A toolbar on top,
  the pane takes the rest.
- Toolbar: "Zoom out", the level in % (`aria-live="polite"`), "Zoom in", "Fit to window", "Download as SVG",
  "Close". The buttons zoom around the centre of the pane.
- Pane: `overflow-hidden`; the content fills it, with the SVG at 100 % width and height and no `max-width`. The
  `viewBox` then fits the diagram, so scale 1 *is* the fitted view. Zoom and position are a CSS
  `transform: translate(x, y) scale(s)` with its origin at the top left, on the content.
- Wheel: a native listener with `passive: false`, because React's cannot prevent scrolling. Factor
  `Math.exp(-deltaY * 0.0015)` at the cursor.
- Drag: with the primary button. After 4 px the pane captures the pointer and `panned` is set. The click that
  follows a pan is stopped in the capture phase, so no link opens; a click from the keyboard is not. Only the first finger
  drags. A double click fits the view, as in the cockpit.
- Keys: a `keydown` listener on `window` in the capture phase while the dialog is open. `+`/`=`, `-`/`_` and `0`
  zoom unless Ctrl, Meta or Alt is held (the browser's own zoom keeps working). It stops the propagation of each
  key, so `/` never reaches the listener in `App.tsx`. On `window`, because after a click on the diagram the focus
  is on the page's body and the dialog would not see the keys. `Esc`, Tab and Enter are the browser's.
- A `popstate` closes the dialog, because the browser's Back can hide its pane (see the last row above).

**3. `src/components/MermaidDiagram.tsx`.**

- Next to "Copy diagram source", once the chart is drawn: "Expand diagram" and "Download as SVG". They appear on
  hover and on focus, as the copy button does. Before the drawing and in the error box they do not exist.
- A double click on the diagram, except on a link, expands it as well.
- `expanded` is state of this component, which stays mounted while an answer streams. The dialog gets the same
  `html` object, so the SVG is not written again. When it closes, the focus goes to the "Expand diagram" button with
  `preventScroll`; after a double click the browser would not do that itself.
- Links in the dialog use the existing `openLink`.
- Download: pass the SVG element that the page shows, at the diagram also when the dialog is open, to `toSvgFile` and
  save `diagram.svg`. Nothing is drawn again. If this fails, "The diagram could not be exported: …" appears as
  `role="alert"` at the diagram and in the dialog.

**4. `src/utils/diagramFile.ts` (new).**

- `toSvgFile(svg: SVGSVGElement, background): string` works on a copy of the SVG and replaces each `foreignObject` (an
  HTML label) with a group of SVG text. If it stands in a `<switch>` next to a plain text version, the group replaces the
  whole `<switch>`. In the group, for each piece of text of a line as the browser shows it:
  - its position from `Range.getClientRects()`, turned into the coordinates of the label with the inverse of
    `getScreenCTM()`, so the size in the page and scrolling do not matter; the baseline from the font's ascent and
    descent (`measureText`);
  - its colour, font, weight, style and decoration from the computed style, written as a `style`, because the rules in
    Mermaid's own `<style>` would win over attributes;
  - a `rect` for each element of the label with a background colour, such as the labels of arrows.
- A label with something other than text (a formula, an image) is refused with "it has labels with more than text".
- It sets `width` and `height` in pixels from the `viewBox` (rounded up), removes the inline `max-width`, puts a `rect`
  with the background first, and writes XML with `XMLSerializer`. If the result cannot be read as XML, it throws.
- `saveFile(name, text, type)` saves through a Blob URL and a link with `download`, then releases the URL.

`src/okf/diagrams.ts` does not change; the `fileSource` of the first attempt goes, with its tests.

**5. A new diagram starts anew.** `CodeBlock` gives `MermaidDiagram` its source as `key`. After Back the same place can
show another document's diagram, before the dialog hears of `popstate`; without the key it would start expanded.

**6. One frame.** `CodeFrame`, in `CodeBlock.tsx`, is the `pre` renderer for documents and chat. It leaves out the
`pre` around a non-empty `mermaid` block and keeps it for all other code. It is one constant component, so diagrams
are not mounted again while an answer streams. The question "is this a diagram?" is one function, used by both
renderers.

| Proposal | Where |
|---|---|
| Expand | 2, 3 |
| Zoom and pan | 1, 2 |
| Export | 3, 4 |
| One frame | 6 |

## Contract Changes

None — only kb-explorer changes. The REST API and the MCP tools stay as they are.

## Data & Persistence

None — zoom and position live as long as the dialog; nothing is stored.

## Events & Messaging

None — no server and no messages are involved.

## Domain, State & Orchestration

| State of the diagram | Buttons | Dialog |
|---|---|---|
| Unfinished in a streaming answer (plain code) | none | no |
| Being drawn | Copy | no |
| Drawn | Copy, Expand, Download | open or closed |
| Cannot be drawn | Copy, in the error box | no |

A failed export changes none of these states; it only shows the message, until the next attempt.

## Alternatives & Decisions

- **Decision: the native `<dialog>`.** It gives the modal state, `Esc`, the focus trap and the inert page without a
  dependency (P-06). Rejected: Radix Dialog as in the cockpit (a new library for one dialog); a `div` with our own
  focus trap (more code, easier to get wrong).
- **Decision, changed after the code review: the file is the page's own drawing, with its labels turned into SVG text.**
  The first design drew the diagram again with Mermaid's text labels. That was built, and four rounds of code review
  each found files that differ from the page (see the table under Context), many of them without a message. Rejected:
  - drawing again and correcting the differences: they are many, depend on the diagram type and change with Mermaid;
  - drawing again and refusing a file with different labels: it was built too. It cannot see colours and positions, and it
    refuses ordinary diagrams, such as a decision `{qty>0}`;
  - saving the page's SVG unchanged: it is not valid XML, and many drawing tools do not show HTML labels.
  This also keeps bold and other formatting, which the first design gave up.
- **Decision: always `diagram.svg`.** Rejected: a name from the document or heading; a chat answer has neither, and
  the browser numbers repeated downloads.
- **Decision: the page's dark colours in the file,** as assumed in the proposal.
- **No new dependency and no build change.**

## Risks & Mitigations

| Risk | Mitigation |
|---|---|
| An open dialog in a hidden pane blocks the page | Closed on `popstate`; the view cannot change in another way while a modal dialog is open. Test in `App.test.tsx` |
| The dialog repeats the ids of the diagram in the page (arrow heads, styles) | Both come from the same drawing, so the ids mean the same; the one in the page stays rendered. Browser check compares arrow heads |
| A label is not where the page shows it, for example with a rotated or scaled group | Positions are measured in the coordinates of each label; the browser check compares page and file by pixels for all diagram types |
| The font of the page is missing where the file is opened | Accepted; the file names fallback fonts, and labels may be slightly wider or narrower |
| jsdom has no `showModal`, `PointerEvent` or `createObjectURL`, no layout, and cannot draw with Mermaid | Tests stub them, the measured positions included. The real behaviour is checked in Chrome with a production build and stubbed answers, and recorded in verification.md |

## Test Strategy

Unit tests (`*.test.ts`) run with `node --test`, component tests (`*.test.tsx`) with vitest. All are new unless noted.
Test data uses the lending library names of the existing tests (P-01).

| AC | Level | Test | What it asserts |
|---|---|---|---|
| AC-1 | component | `MermaidDiagram.test.tsx` "the button and a double click expand the diagram" | The dialog opens as modal and contains the diagram; a double click on a link does not expand |
| AC-1 | browser check | the 17 oms diagrams | The pane is at least 90 % × 80 % of the window and each diagram lies completely inside it |
| AC-2 | unit | `zoom.test.ts` | Limits 0.2 and 10; the point under the cursor stays in place; there and back gives the same view |
| AC-2 | component | `DiagramDialog.test.tsx` "buttons, wheel and keys zoom, 0 and Fit to window restore" | Level and transform after each; Ctrl with `+` is left to the browser |
| AC-3 | component | `DiagramDialog.test.tsx` "dragging moves the diagram and does not open a link" | The transform follows the pointer; no `window.open` after a drag, one after a click |
| AC-4 | component | `MermaidDiagram.test.tsx` "closing returns the focus to Expand diagram" | After "Close" and the `close` event, also when opened by a double click |
| AC-4 | component | `App.test.tsx` "an open diagram keeps / from the search and closes on Back" | The focus does not move to the search; `popstate` closes the dialog, and it does not open again in the document Back leads to |
| AC-4 | browser check | document and chat | Real `Esc`; the scroll position is the same before and after |
| AC-5 | component | `ChatPanel.test.tsx` "an expanded diagram stays open while the answer streams" | The same dialog element with the same transform after more text |
| AC-6 | component | `MermaidDiagram.test.tsx`, `ChatPanel.test.tsx` (extends the existing cases) | Neither button for a chart being drawn, one that fails, or an unfinished block |
| AC-7 | component | `diagramFile.test.tsx` | Size from the `viewBox`, background first, well-formed, also with links, `&nbsp;` and `>`; each line of an HTML label becomes a text at its measured place with its colour and weight; a label's background; `<switch>`; formulas and images throw |
| AC-7 | component | `MermaidDiagram.test.tsx` "Download as SVG saves the file, or says why not" | The Blob and the name; the message on failure, at the diagram and in the dialog |
| AC-7 | browser check | the 17 oms diagrams and 44 of 19 types | The downloaded file parses as XML, opens as an image, has no `foreignObject`, and looks the same as the page, compared by pixels |
| AC-8 | component | `MermaidDiagram.test.tsx` "diagrams are drawn with the strict security level" (existing) | Strict; the file comes from that drawing |
| AC-8 | browser check | a diagram with a script, a handler and a `javascript:` link | None of them in the dialog or in the file |
| AC-9 | component | `DocumentViewer.test.tsx`, `ChatPanel.test.tsx` "a diagram has one frame" | No `pre` around a diagram; other code still has it |

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | No repository name in code or tests; the oms diagrams are only read by the browser check, which is not committed |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path is taken from a request and nothing is written; the file is saved by the user's browser |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No tool or endpoint changes |
| P-04 | Retrieval changes are measured | n/a | Indexing and search are not touched |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Each AC has at least one unit or component test, written first; browser checks come on top |
| P-06 | Simplicity and dependencies | comply | No new dependency; native `<dialog>`, two small modules and one component |
| P-07 | Observability and errors | comply | kb-server is not touched; a failed export shows its reason in the page |
| P-08 | Documentation follows behaviour | comply | kb-explorer README and its architecture picture in this ticket |

## Knowledge Base Updates

- `kb-explorer/README.md`: expanding, zooming and downloading diagrams, under Documents and Chat; the new files in the
  source tree.
- `kb-explorer/docs/images/kb-explorer-architecture.svg`: `DiagramDialog` next to `MermaidDiagram`.
- Follow-up in the oms repository, not in this ticket: `oms-knowledge-base/tools/kb-explorer.md`.
