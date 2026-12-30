# Design — KS-0021: Render Mermaid diagrams in kb-explorer chat answers

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

All paths are under `kb-explorer/src`.

- **Documents.** The `code` renderer inside `components/DocumentViewer.tsx` draws `mermaid` blocks with
  `MermaidDiagram`, highlights other blocks that name a language with `react-syntax-highlighter` and
  `omsCodeTheme`, and adds "Copy code". It keeps `copiedCode` as state of the viewer.
- **Chat.** `components/ChatPanel.tsx` renders an answer with `remarkGfm`, the `rehypeCitations` plugin
  (which skips `pre`) and `ANSWER_COMPONENTS`, one constant object with a rule for `a`. Each streamed
  piece renders all answers again.
- **`components/MermaidDiagram.tsx`** draws in an effect on `chart` and writes the SVG into a `ref`.
  Two defects matter here:
  - After an error the element with the `ref` is gone, so a later, valid `chart` is never drawn.
  - When Mermaid cannot draw, it leaves its own error element at the end of `body`.

Closest examples: `okf/citations.ts` with its test (a small Markdown plugin as pure logic), and
`AnswerLink` in `ChatPanel.tsx`.

**Checked in headless Chrome with the installed Mermaid 11.17:**

| Question | Result |
|---|---|
| Error element left in `body` | Yes by default; none with `suppressErrorRendering: true` |
| Script, `onerror`, `javascript:` links, `call` | None in the SVG, also with an `init` line that asks for `securityLevel: loose` |
| Drawn while its pane is `hidden` | The normal size (260 × 70) when shown |
| Position of an unclosed block in the Markdown tree | From the opening fence to the end of the text, so its last line is not a fence |

## Approach

### 1. One code renderer for both (`components/CodeBlock.tsx`, new)

`CodeBlock` is the `code` renderer moved out of `DocumentViewer`, with "copied" as its own state. It
takes the props that react-markdown passes and returns:

- `MermaidDiagram` for `mermaid`;
- the highlighted block with "Copy code" for another language;
- a plain `code` element for inline code and blocks without a language.

`DocumentViewer` uses `code: CodeBlock`, and its `copiedCode` state goes. `ChatPanel` adds
`code: CodeBlock` to `ANSWER_COMPONENTS`. That object stays constant, so a drawn diagram is not mounted
again when text follows.

### 2. Unfinished diagrams (`okf/diagrams.ts`, new)

```ts
/** Whether a fenced block's source ends with the fence that closes it. */
export function isClosedFence(source: string): boolean;

/** remark plugin: a mermaid block that is not closed becomes a block without a language. */
export function remarkOpenDiagrams(): (tree: MdastNode, file: { value: unknown }) => void;
```

- `isClosedFence` compares the first and the last line. The last line must be a different line and hold
  only a fence of the same character that is at least as long. `>` and spaces may come before it, for
  blocks in quotes and lists.
- The plugin takes each `mermaid` block's source from the text by its position. An open block loses its
  language, so `CodeBlock` shows it as plain code. When the closing fence arrives, the next render
  draws the diagram.
- Only the chat uses the plugin. The rule looks at the text and not at the answer's status, so an answer
  that ends inside a block needs no rule of its own (AC-4).

### 3. The diagram (`components/MermaidDiagram.tsx`)

- The result is state, `{ chart, svg } | { chart, error }`, and the SVG is set through
  `dangerouslySetInnerHTML`. The effect ignores a result that arrives after `chart` changed or the
  component was removed. A valid `chart` after an invalid one is then drawn.
- `mermaid.initialize` also gets `suppressErrorRendering: true` and an explicit `securityLevel: 'strict'`.
  That is the default today; written down, it cannot change with an update.
- On an error the box shows the message and below it the source in a `pre`.

### 4. The chat (`components/ChatPanel.tsx`)

- The Markdown part of an answer becomes `AnswerText`, wrapped in `memo` with `text` and `rehypePlugins`
  as props. Finished answers are then not parsed and highlighted again with each streamed piece. Links
  read their context as before, so they stay up to date.
- **Staying at the end.** A diagram appears a moment after its text and makes the answer longer, which
  would push the end out of view. `ChatPanel` remembers whether the reader is at the end (only scrolling
  up leaves it), and a `ResizeObserver` on the conversation scrolls to the end when it grows.

## Contract Changes

None — the REST API and the MCP tools are unchanged.

## Data & Persistence

None — nothing is stored.

## Events & Messaging

None — the chat's event stream is unchanged.

## Domain, State & Orchestration

What a `mermaid` block shows:

| Block | Chat | Document |
|---|---|---|
| Not closed | source as plain code | as today: Mermaid gets what is there |
| Closed, being drawn | an empty box | an empty box, as today |
| Closed, valid | the diagram | the diagram |
| Closed, not drawable | error and source | error and source |

## Alternatives & Decisions

- **Decision: find open blocks in a remark plugin.** The alternative was to draw diagrams only when the
  answer has ended. That is simpler, but breaks AC-3, and a stopped answer would still try a half-written
  diagram. Trying to draw each piece and hiding errors would flicker and cost time per piece.
- **Decision: share `CodeBlock` instead of copying the renderer.** Two copies would drift apart, as the
  missing diagrams in the chat show.
- **Decision: `suppressErrorRendering` instead of removing Mermaid's element.** It is the library's own
  option and needs no knowledge of its element ids.
- **Decision: `memo` on the Markdown part, not on the whole answer.** `App` creates a new `onSelectDoc`
  with each render, so `memo` on `Answer` would never apply.
- **Changed during verification: a `ResizeObserver` instead of CSS scroll anchoring.** The approved design
  used `overflow-anchor` with an empty last element. Browsers do not anchor
  at scroll offset 0, so a short first answer whose diagram made it longer than the pane still lost its
  end. The CSS also switched off normal anchoring for a reader who had scrolled up. `ChatPanel` now remembers
  whether the reader is at the end and, if so, scrolls to the end when the conversation grows.
- **Changed during verification: links in diagrams.** `click A "https://…"` replaced the page and lost the
  conversation. Web links now open a new tab, other links do nothing, in documents too.
- **Changed during verification: one rule for the language.** `languageName` is used by the plugin and by
  `CodeBlock`, so `mermaid{theme=dark}` is treated the same way by both.

No new dependency: Mermaid and the highlighter are already used by documents.

## Risks & Mitigations

- **Content written by a model.** `strict` plus the test for AC-8 with the real library. The SVG goes into
  the page as it does for documents today.
- **Mermaid in tests.** jsdom has no layout, so Mermaid cannot draw there. Component tests use a mock that
  records its calls. What needs the real library (AC-1, AC-5, AC-8, AC-9) is also checked in headless
  Chrome during verification, with a stubbed answer, and recorded in verification.md.
- **Documents change by accident.** Moving the renderer must not change them. `DocumentViewer.test.tsx`
  gets tests for highlighted code and a diagram before the move, and the 17 diagrams of the oms knowledge
  base are drawn again in Chrome.
- **A fence that is closed and then continues.** While streaming, three backticks can arrive before further
  characters on the same line. The block then counts as closed for one piece. This is rare and corrects
  itself.

## Test Strategy

Component tests: `components/ChatPanel.test.tsx` and `components/DocumentViewer.test.tsx` (vitest, mocked
Mermaid), and the new `components/MermaidDiagram.test.tsx`. Pure logic: the new `okf/diagrams.test.ts`
(`node --test`).

| AC | Level | Test | What it asserts |
|---|---|---|---|
| AC-1 | component + browser | ChatPanel.test.tsx: "a diagram in an answer is drawn" | Mermaid gets exactly the block's source; the SVG and the copy button are there; the source text is not |
| AC-2 | unit + component | diagrams.test.ts: open and closed fences (tildes, longer fences, quotes, lists, only the opening line); ChatPanel.test.tsx: "an unfinished diagram shows its source" | The source is in a `code` element; Mermaid is not called; no error |
| AC-3 | component | ChatPanel.test.tsx: "a finished diagram is drawn once while the answer streams" | One call after the closing fence, still one after more text, and the same SVG element |
| AC-4 | component | ChatPanel.test.tsx: "an answer that ends inside a diagram shows its source" | For Stop, an error event and `incomplete` |
| AC-5 | component + browser | MermaidDiagram.test.tsx: "a diagram that cannot be drawn shows the error and its source", "a valid diagram after an invalid one is drawn"; ChatPanel.test.tsx: "text after a broken diagram is still shown" | Message, source, text; `suppressErrorRendering` is passed; browser: `body` has no additional element |
| AC-6 | component | ChatPanel.test.tsx: "code in an answer is highlighted and can be copied" | Token elements exist; the clipboard gets exactly the code |
| AC-7 | component | ChatPanel.test.tsx: "plain code stays plain and an inline path stays a link" | No copy button and no tokens; the link opens the document |
| AC-8 | component + browser | MermaidDiagram.test.tsx: "diagrams are drawn with the strict security level"; browser: the three inputs of the Context table | `securityLevel: 'strict'` is passed; the real SVG has no script, handler or `javascript:` link |
| AC-9 | component + browser | ChatPanel.test.tsx: "a diagram that finishes while the document is shown is there in the chat"; browser: its size | The SVG exists after the switch; its width and height are above zero |

Added during verification: ChatPanel.test.tsx "stays at the end when the conversation grows, unless the reader
has scrolled up" and "an empty block is empty"; MermaidDiagram.test.tsx "a web link in a diagram opens in a
new tab, any other link does nothing".

AC-8 and the size in AC-9 depend on the real library and layout. The automated tests guard our part, the
option and the drawing; the browser proves the outcome.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Tests use the lending library's names |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path or file access changes |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No tool, resource or endpoint changes |
| P-04 | Retrieval changes are measured | n/a | No indexing, ranking or search parameter changes |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Test Strategy: every AC has an automated test, written before its code; the browser adds what jsdom cannot show |
| P-06 | Simplicity and dependencies | comply | No new dependency; the renderer is shared, not copied |
| P-07 | Observability and errors | n/a | kb-server is unchanged; a diagram error is shown in place |
| P-08 | Documentation follows behaviour | comply | The kb-explorer README is updated in this ticket |

## Knowledge Base Updates

- `kb-explorer/README.md`: diagrams and highlighted code in the Chat feature, the source next to a diagram
  error in Documents, and `CodeBlock` and `diagrams` in the source tree.
- Follow-up in the oms repository: the Chat section of `oms-knowledge-base/tools/kb-explorer.md`, together
  with the open follow-up of KS-0020.
