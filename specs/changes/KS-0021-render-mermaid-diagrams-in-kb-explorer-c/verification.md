# Verification — KS-0021: Render Mermaid diagrams in kb-explorer chat answers

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

The tests are in `ChatPanel.test.tsx` unless another file is named; all passed (evidence/kb-explorer-1.log).
They use a stand-in for Mermaid. "Browser" is the check with the real library under Goal Assessment.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | A diagram in an answer is drawn | "a diagram in an answer is drawn"; browser: 156 × 324 px | PASS |
| AC-2 | An unfinished diagram shows its source | "an unfinished diagram shows its source"; `diagrams.test.ts`; browser: partial source, no error | PASS |
| AC-3 | Drawn when its block closes, and only once | "a finished diagram is drawn once while the answer streams": one call, the same element afterwards | PASS |
| AC-4 | An answer that ends inside a diagram shows its source | "an answer that ends inside a diagram shows its source": Stop, error, step limit | PASS |
| AC-5 | A broken diagram shows error and source; nothing left on the page | `MermaidDiagram.test.tsx` "a diagram that cannot be drawn shows the error and its source"; "text after a broken diagram is still shown"; browser: no additional element in `body` | PASS |
| AC-6 | Code is highlighted and can be copied | "code in an answer is highlighted and can be copied" | PASS |
| AC-7 | Plain code and inline paths as before | "plain code stays plain and an inline path stays a link" | PASS |
| AC-8 | No script, handler or `javascript:` link | `MermaidDiagram.test.tsx` "diagrams are drawn with the strict security level" proves the option; browser: three hostile diagrams, 0 scripts, 0 handlers, no `javascript:`, no dialog after clicks on the nodes | PASS |
| AC-9 | A diagram that finishes in the background has a visible size | "a diagram that finishes while the document is shown is there in the chat"; browser: 156 × 324 px | PASS |

## Goal Assessment

Met. Diagrams are now drawn in chat answers as in documents, and code is highlighted, as the requester
added.

**Browser check** (2026-12-30, headless Chrome, production build of the final code, stubbed API and answers).
Besides the results above:

- The end of the answer stays in view when a diagram appears, also in a short first answer.
- A reader who has scrolled up keeps the position through a resize and a switch to the document and back.
- A web link in a diagram opens a new tab, and the conversation stays.
- Documents: 17 of 17 diagrams of the oms knowledge base are drawn, without an error.

**Added after the design was approved,** because reviews found problems: links in diagrams open a new tab or
do nothing, in documents too, and a `ResizeObserver` replaces the CSS for staying at the end (design.md,
Alternatives & Decisions).

Not checked: an answer of a real model. The answers were stubbed, so that no question went to the paid
model.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Test texts are about loans |
| P-02 | Knowledge repositories are read-only and confined | N/A | No path or file access changes |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | kb-server is unchanged |
| P-04 | Retrieval changes are measured | N/A | No retrieval change |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Tests of new behaviour failed first. Those for AC-2, AC-4 and AC-7 passed before the change too and guard it. For AC-8 and the size in AC-9 the browser completes the proof |
| P-06 | Simplicity and dependencies | PASS | No new dependency; one renderer for documents and chat |
| P-07 | Observability and errors | N/A | kb-server is unchanged |
| P-08 | Documentation follows behaviour | PASS | README and architecture diagram; docs-check passes |

## Reviews

| Review | Ran | Findings |
|---|---|---|
| code-review | yes (two rounds: 5 and 3 findings) | 8 |
| security-review | n/a: not required, no security-relevant path is changed | 0 |
| acceptance-review | yes | 4 |

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | A link in a diagram replaces the page and loses the conversation | fixed | `MermaidDiagram.test.tsx` "a web link in a diagram opens in a new tab…" |
| F-2 | code-review | A short first answer still loses its end when the diagram appears | fixed | `ResizeObserver`; "stays at the end when the conversation grows…"; browser |
| F-3 | code-review | The CSS switches off scroll anchoring for a reader who has scrolled up | fixed | CSS removed |
| F-4 | code-review | `mermaid{theme=dark}` flashes errors while it streams | fixed | One `languageName` for both places; `diagrams.test.ts` |
| F-5 | code-review | An answer can load an image from any host, which can leak text of the conversation | rejected | Out of scope: Markdown images in answers did this before. Diagrams are a second way to the same thing, so one fix should cover both. See Follow-ups |
| F-6 | code-review | An empty block shows "undefined" | fixed | "an empty block is empty" |
| F-7 | code-review | A late scroll event makes the chat forget that the reader is at the end | fixed | Only scrolling up leaves the end; case added to "stays at the end…" |
| F-8 | code-review | The same as F-5 | rejected | With F-5 |
| F-9 | acceptance-review | The README does not mention links in diagrams | fixed | Added |
| F-10 | acceptance-review | The design still describes the CSS | fixed | design.md and T-4 updated |
| F-11 | acceptance-review | A last line that is a fence with four or more spaces counts as closed | rejected | Needs unusual output of the model; the effect is an error with the source, and later text corrects it |
| F-12 | acceptance-review | A byte order mark at the start of an answer keeps a diagram as code | rejected | Very unlikely in an answer, and the source stays readable |

The second round's fixes are a few lines, each with a test, so the code review was not repeated.

## Automated Evidence

`evidence/last-run.json`, 2026-12-30 12:22 UTC, result pass, policy check without errors:

- kb-explorer `npm test`: exit 0; 103 node tests and 80 vitest tests, none failed or skipped.
- docs-check: both commands exit 0.
- Outside the run: `npm run lint` and `npx tsc -b` exit 0 on the final code.

## Follow-ups

- **Security:** stop chat answers from loading images from other hosts, in Markdown and in diagrams (F-5),
  for example with a Content-Security-Policy in `nginx.conf` and a rule for images in answers.
- kb-explorer: a diagram has a double frame, in documents too, because its box is inside a `pre`.
- oms: the Chat section of `oms-knowledge-base/tools/kb-explorer.md` (with the follow-up of KS-0020).
- The Docker stack shows the old version until the kb-explorer image is rebuilt.

## Verdict

Verdict: GOAL MET
