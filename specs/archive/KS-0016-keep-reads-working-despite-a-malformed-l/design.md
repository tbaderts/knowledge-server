# Design — KS-0016: Keep reads working despite a malformed link

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

`kb-server/src/main/java/io/kbserver/docs/ConceptLinks.java` builds the link graph for all
documents on first use and keeps it until the index is rebuilt:

- `build()` goes through every document, takes its link targets and calls `resolve(fromPath, target)`.
  Only `readBody` is inside a `try`. An exception from `resolve` leaves `build()`, no graph is kept,
  and the next call fails in the same way.
- `resolve` strips the anchor, then calls `URLDecoder.decode`. That is the decoder for HTML forms: it
  throws on a stray `%` and turns `+` into a space.
- A target that decodes but is not a possible path (`a%00.md`) fails one step later, in `Path.of`,
  with `InvalidPathException`.

The graph is read in two places: `KnowledgeBaseTools.linksSection` (whole-document reads, also used
by chat) and `KnowledgeApiController` (`/api/kb/documents/links`).

The two other link checkers in this repository already behave as proposed. `kb-explorer/src/okf/links.ts`
and `tools/docs-check/docs-check.mjs` use `decodeURIComponent`, which keeps `+`, and both keep a
target they cannot decode as it is written.

Builds on KS-0015, which makes `ConceptLinks.exists` use `DocumentRepository.fileExists`.

## Approach

All changes are in `ConceptLinks`.

1. **Decoder.** `URLDecoder.decode` is replaced by Spring's `StringUtils.uriDecode(path, UTF_8)`. It
   decodes percent escapes only, so `+` stays a plus sign, and it throws `IllegalArgumentException`
   for a malformed escape.
2. **Malformed target.** Decoding and building the path happen in one `try` in `resolve`.
   `IllegalArgumentException` (which includes `InvalidPathException`) gives
   `new Link(target, false)`, with the target exactly as written, including an anchor. Escapes that
   are not valid UTF-8 (`a%ff.md`) do not throw but decode to the replacement character U+FFFD. They
   are treated the same way. A DEBUG line names the document and the target.
3. **Unexpected error in one document.** The work for one document moves to a method
   `linksOf(path)`, which returns its links. `build()` calls it in a `try` and adds to the graph only
   after it has returned, so a failed document leaves nothing half done. A `RuntimeException` is
   logged once at WARN with the document's path and the exception, and the loop continues.

```mermaid
flowchart TD
  B[build: for each document] --> L[linksOf]
  L -->|links| G[add to the graph]
  L -->|RuntimeException| W[WARN with the path, next document]
  L --> R[resolve each target]
  R -->|decodes to a path| E[Link: path, exists or broken]
  R -->|malformed| M[Link: text as written, broken]
```

| Proposal | Where |
|---|---|
| A target that cannot be decoded is kept as broken | step 2, `resolve` |
| `+` means a plus sign | step 1 |
| One failing document is left out with a warning | step 3, `build` and `linksOf` |

## Contract Changes

No field, parameter or status changes. The existing fields can now hold one more kind of value:

- `GET /api/kb/documents/links` → `outgoing[]`: `{"target": "100%.md", "exists": false}`. For all
  other links, `target` stays the full path (`<repository>/…`). For a malformed link there is no
  path, so it is the text from the document.
- MCP `readKnowledgeBase` → "### Links": ``- `100%.md` (broken)``.

Compatible: `target` is a string, and clients already have to handle `exists: false`.

## Data & Persistence

None — the graph is kept in memory only.

## Events & Messaging

None — kb-server sends no messages.

## Domain, State & Orchestration

No states. The rule for a link target is: external addresses and anchors are ignored, as today; a
malformed target is broken; any other target is resolved and checked, as today.

## Alternatives & Decisions

- **Decision: `StringUtils.uriDecode` from Spring.** It is already on the classpath. Rejected:
  - `URLDecoder` with `+` replaced by `%2B` first: works, but keeps the wrong decoder and needs a
    comment to explain it.
  - `java.net.URI`: rejects targets that are fine in Markdown, such as names with `|` or `[`.
- **Decision: a malformed link is broken even if a file with exactly that name exists** (`100%.md`
  on disk, linked as `100%.md`). The correct link is `100%25.md`. Guessing would hide the mistake,
  which other Markdown viewers do show.
- **Decision: catch errors per document, not per link.** Step 2 handles the known causes for each
  link. For an unknown cause, leaving out one document is a small loss, and a single warning is easy
  to act on.
- **Decision: a document that cannot be read now gives a WARN too, instead of DEBUG.** It ends up in
  the same `catch`, and it is the case AC-6 describes: a document is missing from the graph and
  somebody has to be told. The graph is built once per index build, so the log cannot fill up.
- **Decision: only `RuntimeException` is caught.** An `Error`, such as running out of memory, still
  stops the build.
- **Changed after the independent review: a malformed target is marked as such while the graph is
  built.** The risk section calls a malformed text among the "cited by" keys harmless. It was not
  quite: if a file is really named `100%.md` and a link is written with the repository prefix, the
  text equals that file's path. The file then got a false citation, and a valid link to it could be
  dropped as a duplicate. Malformed links are now kept apart, and they do not count as citations.
- **Corrections from the review:**
  - kb-explorer and docs-check also keep a target they cannot decode as written, but then look for a
    file with that name. If `100%.md` exists, the link opens in kb-explorer's document view, while
    the Links panel shows it as broken. Accepted: rare, and the link is wrong.
  - Besides targets with `+`, links with escapes that are not valid UTF-8 change too: they were
    broken before and are now listed as written. A file name that really contains U+FFFD can no
    longer be linked with escapes. Accepted.
- **No new dependency.**

## Risks & Mitigations

- **Links that change status because of the new decoder.** Only targets that contain `+` are
  affected. A link that used `+` for a space worked by accident and now shows as broken. That
  spelling is not valid in a path, and kb-explorer already treats it as a plus sign.
- **The catch hides a programming error.** The warning carries the exception with its stack trace,
  and the tests use exact expectations for the links.
- **The text of a malformed link appears in tool output.** The link pattern allows no spaces or
  closing brackets in a target, so it cannot break the line it is printed on. The same text is
  already returned as part of the document.
- **A malformed text is also a key in the "cited by" lists**, as every broken target is today. It
  could be looked up only by asking for exactly that path. Harmless.

## Test Strategy

`MalformedLinkTest` (new, `kb-server/src/test/java/io/kbserver/`) starts the server on a random port
with a temporary repository, and calls it through the MCP SDK's client and REST, like
`RepositoryConfinementTest`. The repository has a document with `[x](100%.md)` and a valid link, and
two valid documents that link to each other.

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | integration | MalformedLinkTest#otherDocumentsAreReadWithTheirLinks | not an error; the document's text, its links and its "Cited by" list |
| AC-2 | integration | MalformedLinkTest#theMalformedLinkIsListedAsBroken | not an error; `` `100%.md` (broken) `` and the valid link without "(broken)" |
| AC-3 | integration | MalformedLinkTest#restReturnsTheLinksOfEveryDocument | 200 for each document; `100%.md` with `exists: false` |
| AC-4 | unit | ConceptLinksTest#malformedTargetsAreBrokenAsWritten | `a%2`, `a%zz.md`, `a%00.md`, `a%ff.md`, and one with an anchor: exactly these texts, all broken; a valid link in the same document still exists |
| AC-5 | unit | ConceptLinksTest#aPlusSignIsAPlusSign | one document per spelling, because equal targets are listed once: `a+b.md` and `a%2Bb.md` → `a+b.md`, `a%20b.md` → `a b.md`, all existing |
| AC-6 | unit | ConceptLinksTest#aFailingDocumentIsLeftOutWithOneWarning | a `DocumentRepository` that throws for one document: exactly one WARN, with its path; the links and "cited by" entries of the others are complete |
| AC-7 | all | the existing kb-server suite | `./gradlew check` passes with no existing test changed |

The tests for AC-1 to AC-6 must fail before the change.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | the rule is about link syntax; test data is neutral |
| P-02 | Knowledge repositories are read-only and confined | comply | reads only; existence is still checked through `DocumentRepository.fileExists`, which is confined (KS-0015) |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | same tools, parameters, fields and status codes; see Contract Changes |
| P-04 | Retrieval changes are measured | n/a | links are not part of the index or the ranking; the retrieval eval still runs in `./gradlew check` |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | see Test Strategy; failing tests first |
| P-06 | Simplicity and dependencies | comply | one class changes; the decoder comes from Spring, no new dependency |
| P-07 | Observability and errors | comply | a typo no longer turns into an internal error; one WARN names a document that is left out; SLF4J only |
| P-08 | Documentation follows behaviour | comply | kb-server README gets one sentence on malformed links |

## Knowledge Base Updates

- `kb-server/README.md`, `readKnowledgeBase` in the tool table: broken links are marked, and a link
  whose percent escapes are malformed is shown as written.
- The class comment of `ConceptLinks`: the rule for malformed targets.
