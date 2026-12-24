# Design — KS-0015: Serve only documents inside the repository

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

All file access goes through `kb-server/src/main/java/io/kbserver/docs/DocumentRepository.java`:

- **By path:** `resolveAgainstBases(path)` tries `<repository>/<path>`, then the path under each
  repository root. Both use `inside(repo, sub)`, which checks that the normalised path starts with
  the root and is a regular file. It checks neither the file type nor where a symbolic link leads.
  `readResolved`, `readContent` and `readBody` build on it, and through them the MCP tools, REST,
  the `kb://` resources, chat and the indexer.
- **By listing:** `listAll` and `findAllDocFiles` walk each root and keep regular files that
  `DocumentFileUtils.isDocFile` accepts (`.md`, `.markdown`). `Files.walk` does not enter linked
  folders, but `Files.isRegularFile` follows a linked file, so a link that leads outside is listed.
- **Link checking:** `ConceptLinks.exists` also calls `resolveAgainstBases`, and there any existing
  file is a valid target. The test `existingNonMarkdownTargetsAndLinksLeavingTheBundle` fixes this
  for a `.png`, so it has to stay.
- `ConceptLinks.canonical` and `ConceptRelations.canonical` use it for documents only.

Closest existing example: the traversal test `DocumentRepositoryTest.ResolveAgainstBases` and the
error path of `readResolved`.

## Approach

The rule lives in one place, `DocumentRepository`, as two private checks:

- **`confined(repo, file)`**: the file is a regular file, and its real path
  (`file.toRealPath()`) is under the real path of the repository root. If a real path cannot be
  determined, the answer is no.
- **`document(repo, file)`**: `confined`, and `isDocFile` accepts both the name asked for and the
  name of the real file. The second part matters: without it, `notes.md` as a link to `.env` in the
  same repository would still be served.

They are used as follows:

| Place | Today | After |
|---|---|---|
| `resolveAgainstBases` | any regular file under the root | `document` |
| `listAll`, `findAllDocFiles` | regular file and `isDocFile` | `document`, through one shared walk |
| new `fileExists(String path)` | — | same path rules, with `confined` only |
| `ConceptLinks.exists` | `resolveAgainstBases(...) != null` | `documentRepository.fileExists(...)` |

- The lexical check (`normalize`, `startsWith(root)`) stays in front, so `../` never reaches the
  file system.
- `resolveAgainstBases` and `fileExists` share the lookup order (repository prefix, then each root).
- A refused path resolves to nothing, exactly like a missing one. It takes the same way through
  `readResolved`: the alias lookup, then "Document not found in the configured knowledge
  repositories: <path>". No caller needs to change.
- A file skipped in a listing because it leads outside is logged at DEBUG with its path.

```mermaid
flowchart LR
  R[MCP, REST, kb://, chat, index] --> RR[readResolved] --> RA[resolveAgainstBases] --> D{document}
  L[listAll, findAllDocFiles] --> D
  C[ConceptLinks.exists] --> FE[fileExists] --> F{confined}
  D --> F
```

Mapping to the proposal: "only documents can be read" and "real location outside" are `document`;
"same answer as a missing path" follows from resolving to nothing; "still recognised as link
targets" is `fileExists`.

**kb-explorer (added after verification, AC-8).** The server keeps reporting `data.json` as an
existing link target, so the Links panel has to tell documents from other files. `okf/links.ts`
already has that rule for links in the text; it becomes the exported function `isDocumentPath(path)`,
and `LinksPanel` uses it: an existing target that is not a document is plain text, without the
strike-through of a missing one.

## Contract Changes

No signature, field or status changes. The behaviour change, as approved in the proposal:
**BREAKING** for clients that read files other than `.md` and `.markdown` by path. They now get:

- MCP `readKnowledgeBase`: `Error: Document not found in the configured knowledge repositories:
  <path>`, followed by the existing hint to list the documents;
- REST `/documents/read` and `/documents/sections`: the answer for a missing document (500 today;
  the status is review finding M4 and out of scope).

## Data & Persistence

None — nothing is stored. The index is rebuilt at every start.

## Events & Messaging

None — kb-server sends no messages.

## Domain, State & Orchestration

No states. The only validation is the check above, and a refusal is never described as such to the
client.

## Alternatives & Decisions

- **Decision: compare real paths on every read and listing.** Rejected:
  - Checking once at startup and trusting the list afterwards: a file can be replaced by a link
    while the server runs.
  - Refusing every symbolic link (`NOFOLLOW_LINKS`): simpler, but breaks links inside a repository
    and a repository folder that is itself a link (AC-5).
- **Decision: determine the root's real path for each read or walk, not once at startup.** A
  repository folder that is a link can be pointed at a new version while the server runs. With a
  stored value, all documents would then disappear. The cost is one more file system call.
- **Decision: allow by file type, not block by name.** A list of forbidden names (`.env`, `.git`)
  would always miss some.
- **Decision: a separate `fileExists` for link checking.** Rejected: letting links to images and
  JSON files show as broken, which is wrong and fails an existing test.
- **Decision: keep the method name `resolveAgainstBases`.** Its remaining callers all mean
  documents. Renaming would add noise to a security fix.
- **No new dependency.**

## Risks & Mitigations

- **A client reads JSON or YAML through the server today.** Accepted in the proposal; the README
  states what is served.
- **A document disappears and nobody knows why**, because its link leads outside. The README
  explains the rule, and the DEBUG log names the file.
- **Replacing a file between check and read.** This needs write access to the repository, which
  already allows putting any text into a document. Accepted.
- **Hard links** cannot be told apart from ordinary files. Creating one also needs write access.
  Accepted, and stated in the README.
- **Speed:** one real-path lookup per listed file, next to reading and parsing that file. Not
  noticeable.
- **Creating symbolic links on Windows may need extra rights.** Tests that need them are skipped
  there with an assumption, as `ConceptRelationsTest` does for file systems that ignore case. CI
  runs on Linux, so they always run there.

## Test Strategy

`RepositoryConfinementTest` (new, `kb-server/src/test/java/io/kbserver/`) starts the server on a
random port with a temporary repository, and calls it through REST and the MCP SDK's client, like
`McpToolContractTest`. The repository holds valid documents, `.env`, `.git/config`, `data.json`, a
linked file and a linked folder leading outside, and `notes.md` as a link to `.env`.

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | integration | RepositoryConfinementTest#toolsReadDocumentsOnly | each path, with and without the prefix, and `notes.md`: "Document not found", no file content |
| AC-2 | integration | RepositoryConfinementTest#restAnswersARefusedFileLikeAMissingOne | read and sections: not 2xx, no content; status and body equal those of a missing path without timestamp, path and request id |
| AC-3 | integration | RepositoryConfinementTest#aLinkLeadingOutsideIsNotADocument | absent from `/documents`, the overview, search and the resource list; reading it: "Document not found" |
| AC-4 | integration | RepositoryConfinementTest#aFolderLinkLeadingOutsideIsNotFollowed | reading `<folder>/page.md` by MCP and REST gives no content |
| AC-5 | unit | DocumentRepositoryTest.Confinement#linksInsideTheRepositoryAreServed, #aLinkedRepositoryFolderIsServed | listed and read as before |
| AC-6 | unit | ConceptLinksTest#existenceOfOtherFilesAndOfLinksLeadingOutside | `data.json` exists; the missing file and the outside link are broken |
| AC-7 | all | the existing kb-server suite, including RetrievalEvalTest | `./gradlew check` passes with no existing test changed |
| AC-8 | component | LinksPanel.test.tsx: "shows a link to a file that is not a document as plain text" | no button and no strike-through for `data.json`; the document's button calls `onSelectDoc` |

`DocumentRepositoryTest.Confinement` also covers `resolveAgainstBases`, `listAll` and
`findAllDocFiles` for each kind of refused file, for quick feedback.

The tests for AC-1 to AC-4 and AC-6 must fail before the change. AC-5 and AC-7 describe behaviour
that already holds.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | the rule is by file type and location; test data is neutral |
| P-02 | Knowledge repositories are read-only and confined | comply | this closes the gap: links that lead outside are refused, tested over MCP, REST and resources |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | names, parameters and fields stay; the narrower reading is marked **BREAKING** in the approved proposal |
| P-04 | Retrieval changes are measured | comply | indexing covers fewer files only where a link leads outside; the eval figures before and after are recorded in verification.md |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | see Test Strategy; failing tests first |
| P-06 | Simplicity and dependencies | comply | two private checks and one public method in one class; no dependency |
| P-07 | Observability and errors | comply | the existing readable "Document not found" tool error; SLF4J only |
| P-08 | Documentation follows behaviour | comply | kb-server README updated; a note for consumers in the follow-ups |

## Knowledge Base Updates

- `kb-server/README.md` → "Knowledge repositories": only `.md` and `.markdown` files are served;
  other files count as link targets but cannot be read; symbolic links work inside a repository and
  are ignored when they lead outside; hard links cannot be detected.
