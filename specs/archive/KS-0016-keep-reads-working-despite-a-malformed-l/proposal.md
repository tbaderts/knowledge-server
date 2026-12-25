# Proposal — KS-0016: Keep reads working despite a malformed link

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

A whole-document read shows the document's links and the documents that cite it. For this,
kb-server builds a graph of the links in all documents. It decodes percent escapes in each link
target, and a stray `%` that is not a valid escape makes the decoder throw. Nothing catches that, so
the graph of the entire knowledge base fails.

The code review of 2026-12-24 (finding H2) reproduced it: with `[x](100%.md)` in one document,
`readKnowledgeBase` on a different, valid document returned only "URLDecoder: Illegal hex characters
in escape (%) pattern", and `/api/kb/documents/links` returned HTTP 500. It fails again on every
such call until somebody finds and corrects the link. The error names neither the document nor the
link, so that is hard to do.

The class already promises the opposite: broken links are "kept and marked, never an error". The
same decoder also turns `+` into a space, so a correct link to `a+b.md` is reported as broken.

Everybody who reads documents through MCP or chat is affected as soon as one author makes this typo.
If we do nothing, a single character can disable the most used read operation for all repositories.

## What Changes

- A link target that cannot be decoded or is not a possible file path is kept as a broken link, with
  its text as written. All other links and documents are unaffected.
- A `+` in a link target means a plus sign.
- If the links of one document cannot be worked out for any other reason, that document is left out
  of the link graph and a warning names it. The other documents keep their links.

## Scope

### In scope

- The link graph in kb-server, and what reads it: `readKnowledgeBase`, chat and
  `/api/kb/documents/links`.

### Out of scope

- kb-explorer: its own link handling already keeps a target it cannot decode. The start-up problem
  with a malformed address (review finding L1) is separate.
- Which Markdown link forms are recognised.
- A report of all broken links.
- The relation graph, which does not decode its targets.

## Acceptance Criteria

- **AC-1** — Given a repository where one document contains `[x](100%.md)`, when an MCP client reads
  another whole document with `readKnowledgeBase`, then the call is not an error and returns that
  document with its links and "Cited by" list.
- **AC-2** — Given the same repository, when the document with the malformed link is read, then the
  call is not an error, the link is listed as `100%.md` and marked broken, and the document's other
  links are listed as usual.
- **AC-3** — Given the same repository, when `/api/kb/documents/links` is called for each document,
  then the status is 200, and the malformed link appears with `exists: false`.
- **AC-4** — Given links with an incomplete escape (`a%2`), an invalid escape (`a%zz.md`) and an
  escaped null character (`a%00.md`), when the links are requested, then each is reported as broken
  and none causes an error.
- **AC-5** — Given existing files `a+b.md` and `a b.md`, when a document links to `a+b.md`,
  `a%2Bb.md` and `a%20b.md`, then all three links are reported as existing, the first two pointing
  at `a+b.md` and the third at `a b.md`.
- **AC-6** — Given a document whose links cannot be worked out because of an unexpected error, when
  the link graph is built, then one warning in the log names that document, and the links of all
  other documents are available.
- **AC-7** — Given the sample repository, when the existing kb-server tests run, then they pass
  unchanged.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server |
| Contracts (MCP tools, REST) | none; the same fields, with a malformed link as an entry with `exists: false` |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (MCP clients, kb-explorer) | Reads and the links panel keep working. Links with `+` that were wrongly shown as broken now work. |
| Knowledge base | `kb-server/README.md`, if it describes how links are resolved |

## Open Questions

- [resolved] Should a malformed link be dropped or shown? → assumption: shown as broken, with its
  text as written. That matches how other broken links are treated, and helps the author find it.
- [resolved] Is the `+` correction part of this ticket? → assumption: yes. It has the same cause, the
  wrong decoder, and the same line of code changes.
