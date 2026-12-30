# Verification — KS-0020: Give chat the full centre pane in kb-explorer

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

The tests are in `ChatPanel.test.tsx` unless another file is named; all passed (evidence/kb-explorer-1.log).
"Browser" is the check described under Goal Assessment.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Chat takes the main region; no side column; the tree stays | "Chat takes the centre pane"; browser: the answer is 832 px wide (the old column was 384 px) | PASS |
| AC-2 | Document shows what was there before | "Document returns to what was shown": document, search results, home page | PASS |
| AC-3 | A source opens in the document view | "a source opens in the document view, also when its document is the open one" | PASS |
| AC-4 | A citation in the text opens its document, at the anchor | "a citation opens its document at the anchor", "a citation with the server's anchor scrolls to its heading"; `citations.test.ts`; browser: the heading is at the top of the pane after the first and the second click | PASS |
| AC-5 | Unknown paths are not links; web links open a new tab | "unknown paths are not links"; `citations.test.ts` "only a whole known path matches" | PASS |
| AC-6 | Tree, search, Back/Forward and home leave the chat | "opening anything else leaves the chat" | PASS |
| AC-7 | Switching keeps turns, question and scroll position | "switching keeps the conversation, question and scroll position"; jsdom has no layout, so the browser proves the scrolling: 300 px before and after | PASS |
| AC-8 | An answer keeps streaming while the document is shown | "an answer keeps streaming while the document is shown" | PASS |
| AC-9 | The chat names the open document; Summarise asks about it | "Summarise sends a question naming the open document" | PASS |

## Goal Assessment

Met. The goal asks for more room, a toggle between the Markdown view and the chat, and references that
jump back to the Markdown view. All three work, and references include paths cited in the answer's text.
Left out on purpose, as the approved proposal says: reading a document beside the chat.

**Browser check** (2026-12-30, headless Chrome, production build, stubbed API and answer, no page errors):

- The answer is 832 px wide, and the page itself does not scroll.
- The scroll position (300 px) and the unsent question survive a round trip.
- A citation scrolls to its section, twice in a row.
- An answer that finished while the document was shown is at its end when the chat is shown again. A
  document that loaded while the chat was shown is at its anchor.
- Header, space between the title and the search field, old → new:

  | Window | One repository | Two repositories |
  |---|---|---|
  | 1024 px | 24 → 24 px | −56 → −53 px |
  | 1152 px | 24 → 24 px | 24 → 24 px |
  | 1280 px | 114 → 24 px | 24 → 24 px |

  The overlap at 1024 px with two repositories was there before.

Not checked: an answer of a real model. The answers were stubbed, so that no question went to the paid
model.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | Citations match the served document list; the tests use the sample library |
| P-02 | Knowledge repositories are read-only and confined | PASS | No new entry point; only listed paths become links |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | N/A | kb-server is unchanged. Deep links with an old, unencoded anchor still work (`links.test.ts`) |
| P-04 | Retrieval changes are measured | N/A | No retrieval change |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Tests of new behaviour failed first. AC-7 and AC-8 passed when written, as T-1 already kept the panes mounted; they guard it |
| P-06 | Simplicity and dependencies | PASS | No new dependency |
| P-07 | Observability and errors | N/A | kb-server is unchanged |
| P-08 | Documentation follows behaviour | PASS | Both READMEs and the diagram; docs-check passes |

## Reviews

| Review | Ran | Findings |
|---|---|---|
| code-review | yes (three rounds: 3, 3 and 1 findings) | 7 |
| security-review | n/a: not required, no security-relevant path is changed | 0 |
| acceptance-review | yes | 4 |

| Finding | Source | What | Resolution | Notes |
|---|---|---|---|---|
| F-1 | code-review | An anchor with a percent sign makes a URL that crashes the app on reload | fixed | Encoded in the URL, decoded tolerantly; `links.test.ts` "an anchor with a percent sign…" |
| F-2 | code-review | The server's anchors differ from the page's ids, so some citations do not scroll | fixed | `serverAnchors`; "a citation with the server's anchor scrolls to its heading" |
| F-3 | code-review | A document path with `#` is not clickable | fixed | `citations.test.ts` "a path with # is a document, not an anchor" |
| F-4 | code-review | An answer that finishes while the document is shown stays below the fold | fixed | "an answer that arrived while the document was shown is scrolled to its end" |
| F-5 | code-review | A document that loads while the chat is shown loses its anchor | fixed | "a document that loads while the chat is shown scrolls to its anchor when it is shown" |
| F-6 | code-review | The wider switch pushes the search over the title in narrow windows | fixed | Icons only below 1280 px; measured above |
| F-7 | code-review | A citation of a heading that contains a link or HTML does not scroll | rejected | Out of scope: kb-server builds the anchor from the raw Markdown. The document still opens, and neither the sample nor the oms pages have such a heading. See Follow-ups |
| F-8 | acceptance-review | The anchor work was not in the design | fixed | Recorded in design.md and in T-4 |
| F-9 | acceptance-review | The same as F-5 | fixed | With F-5 |
| F-10 | acceptance-review | `renewals.md.bak` links its first part | fixed | Case added to "only a whole known path matches" |
| F-11 | acceptance-review | A comment in `useChat.ts` still speaks of a panel | fixed | Reworded |

## Automated Evidence

`evidence/last-run.json`, 2026-12-30 11:19 UTC, result pass, policy check without errors or warnings:

- kb-explorer `npm test`: exit 0; 98 node tests and 62 vitest tests, none failed.
- docs-check: both commands exit 0.
- Outside the run: `npm run lint` and `npx tsc -b` exit 0 on the final code.

One earlier run had eight tests over their 5 s limit. It ran beside a build, lint and type check on a
machine that had just started (load 20 on 4 cores). The same code passed alone and in the run above.

## Follow-ups

- oms: the Chat section of `oms-knowledge-base/tools/kb-explorer.md` still describes a panel.
- kb-server: build heading anchors from the text without its inline Markdown (F-7).
- kb-explorer: with several repositories the search overlaps the title in a 1024 px window, as before.
- The Docker stack shows the old version until the kb-explorer image is rebuilt.

## Verdict

Verdict: GOAL MET
