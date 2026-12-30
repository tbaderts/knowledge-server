# Design — KS-0020: Give chat the full centre pane in kb-explorer

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

All paths are under `kb-explorer/src`.

- **Shell.** `App.tsx` holds `chatOpen`. When it is true, a `w-96` aside named "Chat" takes the place
  of the "On this page" aside. `main` shows the search results or the document, by
  `session.showing` (`okf/searchSession.ts`). `handleSelectDoc(path, anchor)` is the one way to open a
  document: it sets the state, pushes the URL and dispatches `openResult`.
- **Chat.** `hooks/useChat.ts` lives in `App`, so turns and a running request survive closing the
  panel. The unsent question is local state of `components/ChatPanel.tsx`, and the panel scrolls to
  the end when it mounts, so both the question and the scroll position are lost today.
- **Answers.** `ChatPanel` renders them with plain `ReactMarkdown`: no link handling, so a relative
  link would leave the app. Sources are buttons that call `onSelectDoc(path)`.
- **Anchors.** `DocumentViewer` scrolls to `anchor` in an effect on `[document, anchor]`. Opening the
  same document at the same anchor again does not scroll.

Closest examples: the cockpit's `KnowledgeBaseView.tsx` (`CentreView`: a switch over one pane, and
`openDocument` that switches back); the link renderer in `DocumentViewer.tsx`; the segmented control
in `SearchBar.tsx`; `okf/links.ts` with `links.test.ts` for pure logic.

## Approach

```mermaid
flowchart LR
  switch[Header switch: Document / Chat] --> view
  open[handleSelectDoc: tree, source, citation, links] -->|document| view
  search[submit, mode change with a query] -->|document| view
  nav[Back/Forward, home link] -->|document| view
  view{view} -->|document| doc[results or document + On this page]
  view -->|chat| chat[ChatPanel, max-w-4xl]
```

### 1. The view (`App.tsx`)

- `chatOpen` becomes `const [view, setView] = useState<'document' | 'chat'>('document')`.
- The Chat button becomes a segmented control with the look of the search mode control:
  `role="group"`, `aria-label="View"`, buttons **Document** and **Chat** with `aria-pressed`.
- `main` holds both panes, always mounted. The inactive one has the `hidden` attribute:
  - `<div hidden={view !== 'document'}>` around today's results and document markup;
  - `<section aria-label="Chat" hidden={view !== 'chat'}>` around `ChatPanel`.
- The "On this page" aside shows when `view === 'document' && selectedDoc && !showingResults`. The
  chat aside is removed.
- `setView('document')` is called in:
  - `handleSelectDoc`, `goHome` and `onPopState`;
  - `onSearch`, when the trimmed query is not empty;
  - `onModeChange`, when the session has a query, because that runs the search again.
- `onClear` (Esc in the search field) does not change the view: it only resets the search.

### 2. The chat pane (`ChatPanel.tsx`, `index.css`)

- New prop `active: boolean`. The status query gets `enabled: active`, so a reader who never opens
  the chat causes no request, and the status is read again each time the chat is shown, as today.
- The header, the conversation and the form each get an inner `mx-auto w-full max-w-4xl` container.
  The conversation's scroll container stays full width, so its scrollbar is at the pane's edge.
- Answers use the document's text size: the class `chat-markdown` and its rule are removed.
- With an open document, its path is shown as text beside "Summarise this document".

### 3. Citations (new `okf/citations.ts`, used by `ChatPanel`)

Pure functions over the known document paths, from the shared `['documents']` query:

```ts
export interface Citation { path: string; anchor?: string }

/** Matches the known paths, longest first, with an optional #anchor; null without documents. */
export function citationPattern(paths: string[]): RegExp | null;

/** The document an answer's link names, or null when it is not a known document. */
export function citationForHref(href: string, known: ReadonlySet<string>): Citation | null;

/** rehype plugin: wraps known paths in text and inline code in links; skips `a` and `pre`. */
export function rehypeCitations(pattern: RegExp | null): () => (tree: HastNode) => void;
```

- A path matches only as a whole: the characters before and after it must not be letters, digits,
  `_`, `-` or `/` (nor `.` before it). `other/sample/x.md` and `sample/x.mdx` do not match
  `sample/x.md`, while a full stop at the end of the sentence is fine. Paths are escaped before they
  go into the pattern.
- The plugin writes `href` as `encodeURI(path)` plus the anchor, the form a Markdown link has.
  One `a` renderer in `ChatPanel` then handles both:
  - a known document: a link with `href={locationForDoc(path, anchor)}`. A plain click calls
    `onSelectDoc(path, anchor)`; a click with a modifier key keeps the browser's behaviour, as for
    the home link;
  - `http(s):` and `mailto:`: `target="_blank" rel="noopener noreferrer"`;
  - anything else: a `span` with the target as its title, as in `DocumentViewer`.
- `ChatPanel` memoises the pattern, the plugin list and the renderer on the documents and passes
  them to `Answer`, so links are not mounted again with each streamed piece. `onSelectDoc` in
  `ChatPanelProps` gets the optional `anchor`.

### 4. The same anchor twice (`DocumentViewer.tsx`)

`App` counts the calls of `handleSelectDoc` in `visit` and passes it to `DocumentViewer`, whose
scroll effect depends on `[document, anchor, visit]`. A citation then scrolls to its section even if
that section was opened before and the reader has scrolled away. Switching the view does not change
`visit`, so it does not move the document.

## Contract Changes

None — the explorer uses the existing REST endpoints unchanged. Only component props change.

## Data & Persistence

None — the view, the conversation and the unsent question live in memory, as the conversation does
today.

## Events & Messaging

None — no messages are involved. The chat's event stream is unchanged.

## Domain, State & Orchestration

| Trigger | View after it |
|---|---|
| Switch: Document or Chat | the one chosen |
| A document is opened (tree, result, link, relation, source, citation) | document |
| A search with a query; the mode changes while a search is active | document (results) |
| Browser Back/Forward; the home link | document |
| Esc in the search field; an empty search; a question, Stop or Clear | unchanged |

A streaming answer does not depend on the view: `useChat` stays in `App`, and only Stop and Clear
abort the request. Text that arrives while the pane is hidden is scrolled to its end when the reader
is back.

## Alternatives & Decisions

- **Decision: keep both panes mounted and hide one.** The alternative was to unmount the inactive
  pane and to save and restore the question and scroll positions. That needs more code and a rule
  against the scroll to the end on mount. Checked in headless Chrome: an element inside a `hidden`
  parent keeps its scroll position, also when its content grows and `scrollTo` is called meanwhile.
- **Decision: the switch is in the header.** The cockpit has it in a row above the centre pane. Here
  that row would cost height on every document, and the Chat button's place is free.
- **Decision: only known documents become links.** The alternative was to link everything that looks
  like a path. A model can invent a path, and such a link would open an error page. Matching against
  the document list also handles paths with spaces.
- **Decision: a small own tree walk, no new package.** `unist-util-visit` is installed only as a
  dependency of others. Declaring it would save about ten lines (P-06).
- **Decision: `view` is state in `App`, not part of `searchSession`.** The session decides between
  results and document, and "Document" must return to whichever of them was showing.
- **Changed during implementation: the link renderer reads a React context.** The design memoised the
  renderer on the documents. It also needs the current `onSelectDoc`, and the lint rule
  `react-hooks/refs` refuses the ref this takes. One constant component with a context keeps the links
  mounted while an answer streams, which was the aim. Only the plugin is memoised.
- **Changed during verification: anchors.** kb-server's anchors (`MarkdownAnchors`), which the model
  repeats, differ from the page's heading ids for underscores, punctuation between spaces and repeated
  titles. `serverAnchors` in `okf/links.ts` applies the server's rules, and `DocumentViewer` uses it when no
  id matches. This also helps anchors in search results. Changing the heading ids instead would break saved
  deep links. Anchors are now percent-encoded in the URL and decoded tolerantly; old links still work.
- **Changed during verification: a hidden pane scrolls when it is shown.** Both panes get `active`. An
  answer that arrived meanwhile is scrolled to its end, and a document that loaded meanwhile to its
  anchor. Without news the position stays, as AC-7 asks.
- **Changed during verification: icons only below 1280 px.** The switch is wider than the Chat button it
  replaces. With two repositories the search controls then overlapped the title at 1152 px, which they
  did not before. Below Tailwind's `xl` the switch shows its icons, with `aria-label` and a tooltip.

## Risks & Mitigations

- **Hidden content found by tests.** `getByText` also finds hidden elements. Tests use roles within
  the pane; `getByRole` leaves hidden elements out, which the tests rely on (tried with jsdom).
- **Focus.** After a click on a source the focused element is hidden, so the focus returns to the
  page. This is the same as opening a search result today.
- **Cost of matching while streaming.** The pattern is built once per document list. A text without
  `.md` or `.markdown` is skipped before matching.
- **Layout.** jsdom has no layout, so width and scrolling are also checked in a real browser during
  verification, with a stubbed chat answer. The result goes into verification.md.

## Test Strategy

Component tests are in `components/ChatPanel.test.tsx` (vitest, the whole `App` with a stubbed
`kbApi`). Pure logic is in the new `okf/citations.test.ts` (`node --test`). Existing tests that look
for the "Chat" aside move to the "Chat" region.

| AC | Level | Test | What it asserts |
|---|---|---|---|
| AC-1 | component | ChatPanel.test.tsx: "Chat takes the centre pane" | The Chat region is inside `main`; the document, a Chat aside and "On this page" are not accessible; the tree is; `aria-pressed` on both buttons |
| AC-2 | component | ChatPanel.test.tsx: "Document returns to what was shown" | For an open document (with "On this page"), search results and the home page |
| AC-3 | component | ChatPanel.test.tsx: "a source opens in the document view" | View, document and `?doc=`; again for the document already open |
| AC-4 | unit + component | citations.test.ts: matching in text, inline code and links, anchors, boundaries, spaces; ChatPanel.test.tsx: "a citation opens its document at the anchor" | Each form opens the document; `scrollIntoView` is called for the anchor, also the second time |
| AC-5 | unit + component | citations.test.ts: unknown paths, fenced code; ChatPanel.test.tsx: "unknown paths are not links" | No link for an unknown path; an `https` link has `target="_blank"` and the chat stays |
| AC-6 | component | ChatPanel.test.tsx: "opening anything else leaves the chat" | Tree, search, mode change, Back and home each show the document view; Esc does not |
| AC-7 | component | ChatPanel.test.tsx: "switching keeps the conversation, question and scroll position" | Turns, input value and `scrollTop` after a round trip |
| AC-8 | component | ChatPanel.test.tsx: "an answer keeps streaming while the document is shown" | The signal is not aborted; text sent meanwhile is in the answer |
| AC-9 | component | ChatPanel.test.tsx: "Summarise sends a question naming the open document" (extended) | The path is visible and in the question; no action without a document |

Also: "the chat status is read only when the chat is shown" (`chatStatus` is not called on load and
is called again when the chat is shown again).

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | Citations match the served document list; tests use the lending library's names |
| P-02 | Knowledge repositories are read-only and confined | comply | No new path-taking entry point; only paths the server listed become links |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | No tool, resource or endpoint changes |
| P-04 | Retrieval changes are measured | n/a | No indexing, ranking or search parameter changes |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Test Strategy: every AC has a test, written before its code |
| P-06 | Simplicity and dependencies | comply | No new dependency; one view state replaces `chatOpen`; one small pure module |
| P-07 | Observability and errors | n/a | kb-server is unchanged; the inline chat errors stay as they are |
| P-08 | Documentation follows behaviour | comply | kb-explorer README, its diagram and the root README are updated here; the oms page is a follow-up |

## Knowledge Base Updates

- `kb-explorer/README.md`: the shell in Architecture, `citations` in the source tree, and the Chat
  feature (the switch, clickable citations, what is kept).
- `kb-explorer/docs/images/kb-explorer-architecture.svg`: add the chat to the shell and the
  components, where it is missing today, and `citations` to `okf/`.
- `README.md`: "Chat panel" becomes "Chat view".
- Follow-up in the oms repository: the Chat section of `oms-knowledge-base/tools/kb-explorer.md`.
