# Proposal — KS-0020: Give chat the full centre pane in kb-explorer

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Goal (ticket.md): the chat pane is "very limited in size"; toggle between the Markdown view and the
chat, and let a reference in an answer jump back to the Markdown view.

Today the Chat button opens a 384 px column at the right of the document (`App.tsx`, `w-96`).
Answers are Markdown with tables, lists and code blocks, which wrap or scroll sideways at that
width, and long document paths in the sources are cut off. The document beside it loses its outline,
relations and links for as long as the chat is open, so neither side is comfortable to read.

References are also only half usable. The server's system prompt tells the model to cite documents
by path in the answer (`ChatPrompts`), but kb-explorer makes only the "Sources" list below the
answer clickable; a path inside the text is plain text.

The developer cockpit had the same problem and solved it with a Document / Chat switch over one
centre pane. If nothing changes, the chat stays awkward for any answer longer than a few lines.

## What Changes

- **A Document / Chat switch** in the header replaces the Chat button. The centre pane shows one of
  the two. The chat no longer opens as a side column.
- **The chat uses the centre pane**, at the same readable maximum width as a document. The document
  tree stays at the left; the right column (On this page, relations, links) shows only with a
  document.
- **References go to the document.** Clicking a source, or a document path cited in the answer's
  text, switches to Document and opens it.
- **Every other way to open something also leaves the chat:** the tree, a search, browser
  Back/Forward and the home link.
- **Switching loses nothing:** the conversation, an answer still streaming, the unsent question and
  the scroll position are there when the reader returns to the chat.

No API or server change.

## Scope

### In scope

- The switch, the chat layout in the centre pane, and the rules for when the view changes.
- Clickable document paths in the answer's text.
- Tests, and the kb-explorer README.

### Out of scope

- Showing the chat and a document side by side, or a resizable split.
- Putting the chat in the URL, or keeping conversations across a page reload.
- Changes to kb-server, its prompt or the chat API.
- A "back to chat" link in the document; the switch does this in one click.
- The developer cockpit's chat.

## Acceptance Criteria

- **AC-1** — Given a document is open, when the user selects Chat in the header switch, then the
  chat is shown in the main region in place of the document, no chat side column exists, the
  "On this page" column is not shown, the document tree is still shown, and the switch marks Chat as
  the active view.
- **AC-2** — Given the chat is shown, when the user selects Document, then the main region shows
  what it showed before (the open document with its "On this page" column, the search results, or
  the home page) and the switch marks Document as active.
- **AC-3** — Given an answer with sources, when the user clicks a source, then the view switches to
  Document, that document is shown and the address bar has `?doc=<path>`; this also holds when that
  document was already the open one.
- **AC-4** — Given an answer whose text cites a document that exists in the knowledge base, as plain
  text, as inline code or as a Markdown link, with or without `#anchor`, when the user clicks the
  citation, then the view switches to Document and shows that document (at the anchor, if given).
- **AC-5** — Given an answer whose text has a path that matches no document in the knowledge base,
  when the answer is shown, then that path is not clickable; and an `http(s)` link in an answer
  opens in a new tab and leaves the chat in place.
- **AC-6** — Given the chat is shown, when the user opens a document in the tree, submits a search,
  uses browser Back/Forward or clicks the home link, then the view switches to Document and shows
  the document, the results or the home page respectively.
- **AC-7** — Given a conversation, an unsent question in the input and a scrolled conversation, when
  the user switches to Document and back to Chat, then the turns, the unsent question and the scroll
  position are unchanged.
- **AC-8** — Given an answer is streaming, when the user switches to Document and back, then the
  request was not aborted and the answer contains the text that arrived in between.
- **AC-9** — Given a document is open, when the chat is shown, then the chat names that document and
  "Summarise this document" sends a question about it; without an open document the action is not
  shown.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-explorer; docs-check through `impacts` |
| Contracts (OpenAPI / Avro) | None; the REST API and the MCP tools are unchanged |
| Data (tables, migrations) | None |
| Events / Kafka topics | None |
| Consumers (oms-ui, downstream) | None broken. The oms knowledge base describes the chat as a panel (`oms-knowledge-base/tools/kb-explorer.md`, Chat): follow-up there |
| Knowledge base | `kb-explorer/README.md`: the shell description and the Chat feature |

## Open Questions

- [resolved] Where does the switch go? → assumption: in the header, where the Chat button is now, so
  that it needs no extra row above the document. The cockpit has it above the centre pane.
- [resolved] Does a submitted search leave the chat? → assumption: yes. Otherwise the results would
  be invisible while the chat is shown.
- [resolved] Are citations inside the answer's text included? → assumption: yes. "Clicking on a
  reference from chat result" covers them, and the model is told to write them.
- [resolved] Keep the side column as an option next to the full pane? → assumption: no. The goal asks
  for a toggle, and two layouts would double the states to test.
