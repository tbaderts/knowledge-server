# Proposal — KS-0021: Render Mermaid diagrams in kb-explorer chat answers

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Goal (ticket.md): kb-explorer should render Mermaid diagrams. The requester added code highlighting
to this ticket (Log, 2026-12-30).

Documents already do both. A check in headless Chrome on 2026-12-30 drew all 17 diagrams of the oms
knowledge base without an error. Chat answers do neither: `ChatPanel` has its own Markdown rendering
with a rule for links only, so a diagram appears as its source text, and code has no colours and no
copy button.

A model that explains a flow or a state machine often answers with a Mermaid block, or repeats one
from a document it read. The reader then gets the source and has to paste it into another tool. Since
KS-0020 the chat has the width of a document, so there is room for a diagram.

## What Changes

- **Diagrams:** a `mermaid` block in a chat answer is drawn as a diagram, with the same look and
  "Copy diagram source" button as in a document.
- **Code:** a code block with a language is highlighted and has a "Copy code" button, as in a document.
- **While an answer streams,** a diagram is drawn only once its block is complete. Until then its source
  is shown as code, so the reader does not see errors about a half-written diagram.
- **A diagram that Mermaid cannot draw** shows the error and its source in its place. The source is new in
  documents too: today they show only the error, and the source only through the copy button.

No API or server change.

## Scope

### In scope

- Mermaid diagrams and highlighted code in chat answers, during and after streaming.
- The source next to the error of a diagram that cannot be drawn, in chat and documents.
- Tests, and the kb-explorer README.

### Out of scope

- Changing the chat's system prompt so that the model draws more diagrams. This would be a kb-server
  change and needs its own judgement of the answers.
- Zoom, full screen or export of diagrams.
- Repairing invalid Mermaid that a model wrote.
- Highlighting of code blocks without a language; documents do not have it either.
- Links from document paths inside code blocks. KS-0020 leaves fenced code as it is.
- Diagrams in the reader's own questions, which are shown as plain text.

## Acceptance Criteria

- **AC-1** — Given a finished chat answer with a valid `mermaid` block, when it is shown, then the diagram is
  drawn in the block's place with a "Copy diagram source" button, and the block's source text is not
  shown.
- **AC-2** — Given an answer is streaming and its `mermaid` block is not closed yet, when a piece of it
  arrives, then the source so far is shown as code, and no diagram and no diagram error is shown.
- **AC-3** — Given an answer is still streaming, when its `mermaid` block has been closed, then the diagram is
  drawn without waiting for the end of the answer, and text that arrives afterwards does not draw it
  again.
- **AC-4** — Given an answer that ends inside a `mermaid` block (Stop, a failure or the step limit), when it
  has ended, then the source is shown as code, without a diagram error.
- **AC-5** — Given a closed `mermaid` block that Mermaid cannot draw, in a chat answer or a document, when it is
  shown, then the error and the diagram's source are shown in its place, the rest of the text is still
  shown, and nothing is added to the page outside that block.
- **AC-6** — Given a chat answer with a code block that names a language, when it is shown, then the code is
  highlighted, and "Copy code" puts exactly the block's code on the clipboard.
- **AC-7** — Given a chat answer with inline code and a code block without a language, when it is shown, then
  both look as before, and an inline path of a known document is still a link that opens it.
- **AC-8** — Given a `mermaid` block that contains a script, an event handler or a `javascript:` link, when
  the diagram is drawn, then the page contains no such script, handler or link.
- **AC-9** — Given an answer whose diagram finishes while the document is shown, when the reader returns to
  the chat, then the diagram is drawn with a visible size.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-explorer; docs-check through `impacts` |
| Contracts (OpenAPI / Avro) | None; the REST API and the MCP tools are unchanged |
| Data (tables, migrations) | None |
| Events / Kafka topics | None |
| Consumers (oms-ui, downstream) | None |
| Knowledge base | `kb-explorer/README.md`: the Chat feature |

## Open Questions

- [resolved] Is code highlighting included? → yes, the requester asked for it.
- [resolved] What does an unfinished diagram show? → assumption: its source as code. It shows progress, and it
  is what remains when an answer is stopped (AC-4). A placeholder would hide the text.
- [resolved] Does the source next to the error also apply to documents? → assumption: yes. Both use the
  same component, and the source helps the author of a page as well.
- [resolved] Is it safe to draw diagrams that a model wrote? → assumption: yes, with Mermaid's `strict`
  security level, its default, which kb-explorer does not change today. AC-8 proves it.
