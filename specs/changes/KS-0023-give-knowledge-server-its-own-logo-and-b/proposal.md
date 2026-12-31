# Proposal — KS-0023: Give Knowledge Server its own logo and banner

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

The README opens with a plain heading, and the project has no logo. Its link preview on GitHub is the
generated default. kb-explorer shows a small drawing of stacked pages in its header, and the browser
tab shows the logo of Vite, the build tool. Nothing ties the server, the web UI and the repository
together. The maintainer wants the project to look as cared for as its content, with an identity of its
own: it serves any markdown knowledge base and belongs to none (P-01).

Drafts are in [drafts/](drafts/). The logo is a pair of citation brackets around one highlighted
passage: what the server returns for a search. The name is set in Literata, a typeface made for reading
books.

## What Changes

- The README opens with a dark banner in place of the plain heading: the logo, the name, one line on
  what the project does, and its main features.
- The repository gains the logo for light and for dark backgrounds, and the source of the link preview.
- kb-explorer shows the new mark in its header and in the browser tab.

## Scope

### In scope

- `README.md` and `.github/readme/`: banner, logo files, link preview source.
- kb-explorer: the header mark and the favicon; removal of the unused Vite and React logos.

### Out of scope

- The name "KB Explorer", and the web UI's green accent and other colours. Only the mark is amber.
- The architecture and request flow diagrams.
- Loading Literata in the web UI. Only its outlines are used, in the logo.
- Uploading the link preview, and the repository's description and topics on GitHub. They are settings
  of the GitHub repository, not files.

## Acceptance Criteria

- **AC-1** — Given the repository, when `README.md` is read, then its first image is the banner, its
  alternative text names Knowledge Server and "section-level search", and the documentation check passes.
- **AC-2** — Given the banner, both logo files and the link preview source, when their SVG is read,
  then the name is drawn with the same letter outlines in all four apart from position and scale, and
  no text element holds the name.
- **AC-3** — Given every logo file, when its SVG is read, then it has a title that contains "Knowledge
  Server" and loads no font, image or script from outside.
- **AC-4** — Given the link preview source, when its size is read, then it is 1280 × 640.
- **AC-5** — Given kb-explorer, when it renders, then the header holds one image with the accessible
  name "KB Explorer logo" that shows the new mark, its colours come from the design tokens, and its
  link still leads home.
- **AC-6** — Given the built kb-explorer, when `index.html` is read, then the favicon it links to is a
  file in the build that shows the new mark, and the build holds no `vite.svg`.
- **AC-7** — Given the new files, when they are searched for the name of a particular knowledge
  repository (P-01), then there is no match.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-explorer, docs-check; also `README.md` and `.github/readme/`, which belong to no module |
| Contracts (OpenAPI / Avro) | none |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none; users of kb-explorer see a new mark and favicon |
| Knowledge base | none; `kb-explorer/README.md` if it describes the header mark |

## Open Questions

- [resolved] Which of the three concepts in `drafts/concepts.png`? → assumption: A, the cited passage. It
  shows what sets the server apart, a citation of one section, and stays readable at 16 pixels.
- [resolved] Which colour? → assumption: amber, like a highlighter pen. The web UI's green stays for its
  controls, so the mark gets a token of its own.
- [resolved] May the letters be used? → assumption: yes. Literata is under the SIL Open Font License,
  which does not restrict artwork made with it. No font file is added.
