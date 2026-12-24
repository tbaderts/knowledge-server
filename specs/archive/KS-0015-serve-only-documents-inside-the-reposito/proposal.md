# Proposal — KS-0015: Serve only documents inside the repository

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

kb-server is meant to serve the Markdown documents of the configured repositories. When it reads a
path, it checks only that the path is a regular file under the repository folder. The code review of
2026-12-24 (finding H1) reproduced two consequences on a running server:

- **Files that are not documents are served.** `readKnowledgeBase` returned a `.env` file, and
  `GET /api/kb/documents/read` returned `.git/config`, with the credentials in them.
- **A symbolic link leads outside the repository.** A Markdown link file pointing elsewhere was
  read, and its text was indexed and searchable. Policy P-02 says such links are refused.

This affects everybody who serves a folder that is also a Git checkout or holds local settings. The
server has no authentication, so every client that reaches it can read these files. With hosted chat
enabled, the model can read them too, and what it reads goes to the provider. Listing and searching
already cover Markdown files only; reading does not follow the same rule. If we do nothing, a
read-only documentation tool can leak secrets.

## What Changes

- Only documents can be read: files ending in `.md` or `.markdown`, the rule that listing already
  uses. This holds for the MCP tools, the REST API, the `kb://` resources and chat.
- A file whose real location is outside its repository is not listed, indexed, linked to as existing
  or read, whether the file itself or a folder on its path is a symbolic link.
- A refused path gets the same answer as a path that does not exist, so the answer does not reveal
  whether the file is there.
- **BREAKING** for a client that reads other files, such as `.json` or `.yaml`, through
  `readKnowledgeBase` or `/documents/read`. This was never documented. Such files are still
  recognised as existing link targets.

## Scope

### In scope

- Reading, listing, indexing and link checking in kb-server.
- Tests for each kind of refused file, and the kb-server README.
- The Links panel of kb-explorer (added on 2026-12-24 on the requester's decision, see Open Questions).

### Out of scope

- The HTTP status of a missing document (500 today; review finding M4).
- Network exposure, authentication and the `Host`/`Origin` check (M1).
- Unreadable folders at startup (M2).
- Finding secrets written inside Markdown documents.

## Acceptance Criteria

- **AC-1** — Given a repository with `.env`, `.git/config` and `data.json`, when an MCP client calls
  `readKnowledgeBase` with each path, with and without the repository name in front, then each answer
  is the "Document not found" error and contains nothing from the file.
- **AC-2** — Given the same repository, when `/api/kb/documents/read` and `/api/kb/documents/sections`
  are called with these paths, then no answer is a 2xx or contains anything from the file, and the
  status and body are those of a path that does not exist (apart from the path, time and request id).
- **AC-3** — Given a Markdown file name that is a symbolic link to a file outside the repository,
  when the server has started, then the document is not in `/api/kb/documents` or the overview, a
  search for its text finds nothing, no `kb://` resource exists for it, and reading it gives
  "Document not found".
- **AC-4** — Given a folder that is a symbolic link to a folder outside the repository, when a
  Markdown file is read through that folder's path, then the answer is "Document not found".
- **AC-5** — Given a symbolic link to a Markdown file inside the same repository, and a repository
  whose configured folder is itself a symbolic link, when the documents are listed and read, then
  they are served as before.
- **AC-6** — Given a document that links to an existing `data.json`, to a missing file, and to a
  symbolic link that leads outside, when its links are requested, then `data.json` is reported as
  existing and the other two as broken.
- **AC-7** — Given the sample repository, when its documents are listed, read, searched and read by
  a former path (`aliases`), then all existing kb-server tests, including the retrieval eval, pass
  unchanged.
- **AC-8** — Given a document that links to an existing `data.json` and to an existing document, when
  kb-explorer shows its Links panel, then `data.json` is plain text that cannot be clicked and is not
  marked as missing, and the link to the document still opens it.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server, kb-explorer |
| Contracts (MCP tools, REST) | Names, parameters and fields unchanged. Paths of files that are not documents stop being readable (see BREAKING). |
| Data (tables, migrations) | none; the index is rebuilt at every start |
| Events / Kafka topics | none |
| Consumers (MCP clients, kb-explorer) | The Links panel of kb-explorer opened other files too; it now shows links to them as plain text. Links in the document text already opened only Markdown. Repositories whose agents read linked JSON or YAML files through the server need to put the content in Markdown, or read the file directly. |
| Knowledge base | `kb-server/README.md`: which files are served, and how symbolic links are treated |

## Open Questions

- [resolved] The approved proposal said nothing changes in kb-explorer. The verification showed that
  its Links panel opens files such as `data.json`, which the server no longer returns. Fix it here or
  in its own ticket? → The requester decided on 2026-12-24: here. This added AC-8 and the module
  kb-explorer.
- [resolved] Should other text files, such as JSON and YAML, stay readable? → assumption: no. The
  goal is to stop serving files that are not documents, and any list of allowed extensions risks
  including settings with secrets. **Please check this one when approving**, because it is the
  breaking part.
- [resolved] Should Markdown files in hidden folders, such as `.github/`, be left out too, as the
  review suggested? → assumption: no. They are documents and are listed today; removing them is a
  separate decision, and the secrets in the finding are not Markdown.
- [resolved] Should all symbolic links be refused? → assumption: no, only those that lead outside
  the repository. This is what P-02 says, and links inside a repository are legitimate.
