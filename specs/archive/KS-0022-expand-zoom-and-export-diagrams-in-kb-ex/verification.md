# Verification — KS-0022: Expand, zoom and export diagrams in kb-explorer

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

All tests ran and passed in `evidence/kb-explorer-1.log` (120 component tests, 106 unit tests, none skipped). The
browser checks ran in headless Chrome with a production build of the final code and stubbed answers. They are not committed.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Expands, fitted | `MermaidDiagram.test.tsx` "the button and a double click expand the diagram…"; Chrome: pane at least 90 % × 80 % and diagram completely inside, 17 of 17 oms diagrams | PASS |
| AC-2 | Zoom | `zoom.test.ts` (3 tests), `DiagramDialog.test.tsx` "buttons and keys zoom…", "stops at 20 % and 1000 %", "the wheel zooms at the cursor…"; Chrome: same point under the cursor, `0` fits | PASS |
| AC-3 | Drag | `DiagramDialog.test.tsx` "dragging moves the diagram and does not open a link"; Chrome: no tab after a drag, one after a click | PASS |
| AC-4 | Close | `MermaidDiagram.test.tsx` "…closing returns the focus to the button", `App.test.tsx` "an open diagram keeps / from the search…"; Chrome: real `Esc`, focus and scroll position in 17 document diagrams and in the chat | PASS |
| AC-5 | Streaming | `ChatPanel.test.tsx` "an expanded diagram stays open while the answer streams"; Chrome: same view after 14 more pieces | PASS |
| AC-6 | No buttons | `MermaidDiagram.test.tsx` "a diagram that is being drawn or cannot be drawn…", `ChatPanel.test.tsx` "an unfinished diagram shows its source"; Chrome | PASS |
| AC-7 | SVG file | `diagramFile.test.tsx` (18 tests), `MermaidDiagram.test.tsx` "Download as SVG saves the drawing of the page…"; Chrome: see below | PASS |
| AC-8 | Nothing active | `MermaidDiagram.test.tsx` "diagrams are drawn with the strict security level", `diagramFile.test.tsx` "takes no handler or link from a label"; Chrome, three hostile diagrams: no script, handler or `javascript:` in dialog or file, no script ran; two of them are refused as files because of an image in a label | PASS |
| AC-9 | One frame | `DocumentViewer.test.tsx` and `ChatPanel.test.tsx` "a diagram has one frame, other code keeps its own"; Chrome: 17 of 17 | PASS |

**The files in the browser.** Each file was compared with the page: character by character (position, colour, size, weight)
and by pixels, and the pictures with larger differences were looked at.

| Browser | Diagrams | Result |
|---|---|---|
| Chrome | 17 of the oms knowledge base, 47 of our own of 20 types | 63 are well-formed, open as an image, have no `foreignObject` and match the page (at most 1.5 px off). One, a formula, is refused with a message |
| Chrome | 12 special ones: lists, borders, forms, images, turned and cut-off labels | Match the page or are refused with a message. One difference: a wavy red underline is drawn in the colour of the text |
| Firefox 141 | the same 47 | 45 match. One could not be compared by character, because Firefox gives wrong boxes for single letters of scaled SVG text; the label compared as a whole matches. The formula is refused |

## Goal Assessment

The goal is met: diagrams in documents and in the chat can be expanded, zoomed and moved, and the optional export to SVG is
there. The file is the drawing of the page, with text that drawing tools can show and edit.

- Not exported, with a message: diagrams with more than text in a label (formula, list, image) and with an image from
  another address.
- The file has the dark colours of the page, as assumed in the proposal.
- Not tried: Safari, macOS, touch screens, and drawing tools such as Inkscape.
- The Docker image of kb-explorer must be rebuilt before the change is visible there.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No repository name in code or tests; the oms diagrams were only read by the browser checks |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path is taken from a request and nothing is written |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | No tool or endpoint changes |
| P-04 | Retrieval changes are measured | N/A | Indexing and search are not touched |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Tests were written first, for the fixes too. jsdom has no layout, so the unit tests of the export use stubbed positions; the browser checks cover the real ones |
| P-06 | Simplicity and dependencies | PASS | No new dependency |
| P-07 | Observability and errors | PASS | kb-server is not touched; a failed export shows its reason in the page |
| P-08 | Documentation follows behaviour | PASS | README and architecture picture of kb-explorer |

## Reviews

The first design was reviewed in four rounds. The fourth showed that its export was the wrong approach, and the design was
reopened. All reviews were repeated for the new design.

| Review | Ran | Findings |
|---|---|---|
| code-review | yes | 30 |
| security-review | n/a: no security-relevant path is changed | 0 |
| acceptance-review | yes | 5 |

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | First design, round 1: after Back an expanded diagram could open again over another document | fixed | `CodeBlock` gives each diagram its source as `key`; `App.test.tsx` "an expanded diagram does not open again…", Chrome |
| F-2 | code-review | Diagrams with links could not be downloaded | fixed | HTML markup is written as XML; `diagramFile.test.tsx` "writes the HTML markup as XML" |
| F-3 | code-review | Character codes in labels were saved as raw codes | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-4 | code-review | Icons were blown up in the dialog | fixed | Only the root SVG fills the pane; Chrome |
| F-5 | code-review | After a drag, links did not open from the keyboard | fixed | `DiagramDialog.test.tsx` "after a drag a link still opens from the keyboard" |
| F-6 | code-review | Two fingers made the diagram jump | fixed | `DiagramDialog.test.tsx` "a second finger does not move the diagram" |
| F-7 | code-review | A non-breaking space stopped the download | fixed | `diagramFile.test.tsx` "writes the HTML markup as XML" |
| F-8 | code-review | Round 2: some HTML tags were saved as text | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-9 | code-review | `>` was lost from labels | fixed | The new design converts the drawing of the page, so the cause is gone; Chrome |
| F-10 | code-review | Icon codes and formulas were saved as text | fixed | Icon codes: the new design converts the drawing of the page, so the cause is gone. Formulas are refused with a message |
| F-11 | code-review | Round 3: two quoted arrow labels in one line stopped the download | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-12 | code-review | A line break in a quoted label stopped the download | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-13 | code-review | A label with only an icon stopped the download | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-14 | code-review | `>` in an unquoted label stopped the download | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-15 | code-review | A link in the file could have a wrong address | fixed | The new design converts the drawing of the page, so the cause is gone; links are copied as they are |
| F-16 | code-review | Round 4: ordinary flowcharts such as `{qty>0}` were refused | fixed | The new design converts the drawing of the page, so the cause is gone. This round led to the reopened design |
| F-17 | code-review | Titles of styled groups could be unreadable | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-18 | code-review | Section titles of a journey were invisible | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-19 | code-review | Mind map labels were outside their shapes | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-20 | code-review | Long task names of a journey ran over other boxes | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-21 | code-review | Codes that are meant literally were decoded | fixed | The new design converts the drawing of the page, so the cause is gone |
| F-22 | code-review | New design, round 1: text styles inside a label (`text-transform`, spacing, shadow) were not copied | fixed | They are copied, opacity too; `diagramFile.test.tsx` "keeps other text styles…". With `classDef` they were right already |
| F-23 | code-review | Bullets, rules and borders in labels vanished without a message | fixed | Refused with a message, as are form fields and quotes; "refuses labels with more than text…" |
| F-24 | code-review | A file could depend on an image from another address | fixed | Refused with a message; same test |
| F-25 | code-review | The file was released at once, before some browsers have read it | fixed | Released after 40 s; "saves the text under the name…" |
| F-26 | code-review | Labels turned by 90° (swimlanes) were refused | fixed | They are converted; "writes a label that is turned by a quarter", Chrome |
| F-27 | code-review | Text that the page cuts off ran over the drawing | fixed | Cut off in the file as well; "cuts off a label where the page does", Chrome |
| F-28 | code-review | New design, round 2: the diagram could stick to the mouse after a press without a release (Ctrl+click on macOS) | fixed | `DiagramDialog.test.tsx` "a press whose release never came…". Not tried on macOS |
| F-29 | code-review | Labels with x and y could be shifted in Firefox | fixed | Measured in the coordinates around the label; "measures in the coordinates around the label…"; Firefox 141 |
| F-30 | code-review | Safari could lose the first letter of a wrapped line | fixed | The first box that is not empty counts; "finds a character that has an empty box…". Not tried in Safari |
| F-31 | acceptance-review | In ER diagrams the file hid the line behind a label | fixed | No background for an inline element around a block; "paints no background that the page does not…", Chrome |
| F-32 | acceptance-review | The code refuses and cuts off more than the design names | fixed | Recorded here: it refuses labels at an angle, with borders, lists, quotes or form fields, and images from another address; it cuts off text where the page does. Each keeps to the rule of the design: the same as the page, or a message |
| F-33 | acceptance-review | A first exception to the style rules | fixed | Recorded here: `styleRules.test.ts` allows one line of `diagramFile.ts`, which names the styles that are copied from labels and sets none |
| F-34 | acceptance-review | `zoom` was missing in the architecture picture | fixed | Added |
| F-35 | acceptance-review | The test of AC-8 only checks the setting | fixed | Added "takes no handler or link from a label"; the browser result is in the table above |

## Automated Evidence

`evidence/last-run.json`, 2026-12-30 17:54 UTC: PASS.

| Command | Exit code |
|---|---|
| Policy check | 0 errors, 0 warnings |
| kb-explorer: `npm test` | 0 |
| docs-check: `node docs-check.mjs --root ../..` | 0 |
| docs-check: `npm test` | 0 |

`npx tsc -b` and `npm run lint` in kb-explorer were run separately and are clean.

## Follow-ups

- A valid diagram sometimes shows "Mermaid diagram error" when one answer has several: each diagram calls
  `mermaid.initialize`, which resets the settings of one that is still being drawn. From KS-0021. With plain Mermaid a
  swimlane diagram drew 60 of 60 times alone, and 15 of 60 with such a call in between.
- oms repository: `oms-knowledge-base/tools/kb-explorer.md` does not describe the chat pane and the diagrams.

## Verdict

Verdict: GOAL MET
