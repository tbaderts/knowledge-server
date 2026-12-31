# Design — KS-0023: Give Knowledge Server its own logo and banner

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- **README:** it opens with `# knowledge-server` and one bold sentence. `tools/docs-check` checks its sections, links and embedded SVGs;
  `tools/docs-check/test/repo.test.mjs` holds checks on the real repository.
- **Header mark:** `kb-explorer/src/components/KbLogo.tsx`, an inline SVG at 28 pixels in `App.tsx`. Outlines take `currentColor`, the bookmark the
  accent token. The link around it leads home (`App.test.tsx`).
- **Browser tab:** `kb-explorer/index.html` links `/vite.svg` from `public/`, which Vite copies into the build. `src/assets/react.svg` is not used.
- **Style rules:** `styleRules.test.ts` allows no colour value outside `theme/tokens.css`. `contrast.test.ts` checks token contrast.
- **Drafts:** the drawings in `drafts/` are the source of every file below.

## Approach

**1. One drawing.** In a 64 × 64 box: the brackets, two lines of text and the highlighted passage between them. The same shapes in every file but
the favicon.

| File | Content | Colours |
|---|---|---|
| `.github/readme/banner.svg` | Logo, name, one line on what the project does, main features; 1200 × 240 | `#f7f2e8` and `#f5b544` on `#15120d` |
| `.github/readme/logo-dark.svg` | Logo and name, for dark backgrounds | `#f7f2e8`, `#f5b544` |
| `.github/readme/logo-light.svg` | Logo and name, for light backgrounds | `#1f1a12`, `#b45309` |
| `.github/readme/link-preview.svg` | Logo, name, tagline; 1280 × 640 | as the banner |
| `kb-explorer/src/components/KbLogo.tsx` | The mark | `currentColor`, `var(--kb-brand)` |
| `kb-explorer/public/favicon.svg` (replaces `vite.svg`) | Simplified: heavier brackets and the passage, no lines | as the banner |

The name is outlines of Literata. The other text of the banner stays text, as in the diagrams; the link preview has outlines only, since it is
exported.

**2. README.** The banner replaces the heading and the bold sentence, which it repeats:

```html
<p align="center">
  <img src=".github/readme/banner.svg" alt="Knowledge Server: cited, section-level search over your markdown, for coding agents and the people who work with them" width="100%">
</p>
```

**3. kb-explorer.**

- `KbLogo` keeps its props, `role="img"` and `aria-label="KB Explorer logo"`, and draws the mark. `App.tsx` does not change.
- `tokens.css` gains `--kb-brand: #f5b544`, under a comment of its own: the logo only, never a control or a status.
- `index.html` links `/favicon.svg`. `public/vite.svg` and `src/assets/react.svg` are deleted.

## Contract Changes

None — no MCP tool, resource or REST response is involved.

## Data & Persistence

None — nothing is stored.

## Events & Messaging

None — nothing is published.

## Domain, State & Orchestration

None — no behaviour changes.

## Alternatives & Decisions

- **D1 — A token of its own for the amber,** although `--kb-warning` has the same value. A mark in the warning token would change with the warning
  colour, and would read as a status.
- **D2 — The web UI keeps its green accent.** Rejected: an amber accent, which is hard to tell from the warning tone and changes every control.
- **D3 — A simplified favicon.** At 16 pixels the thin lines blur into the passage.
- **D4 — The drawing is repeated in five files, and a test compares them.** Rejected: a generator script, for something that hardly changes.
- **D5 — The README has no `#` heading any more.** GitHub shows the repository's name above it, and the banner's alternative text names the project.
- **D6 — kb-server is a module of this ticket,** only so that `spec verify` runs `RepositoryNeutralityTest`, which scans the whole repository (AC-7).
- No new dependency.
- **Changed during verification:** `root.minSvg` in `docs-check.config.json` goes from 2 to 3, with a test in `brand.test.mjs`. The banner is an
  SVG too, so with 2 a deleted diagram would no longer be reported (finding of the code review).

## Risks & Mitigations

- **Browsers keep a favicon for long.** The new file has a new name, so the old one is not reused.
- **A tool that takes the project's name from the README's first heading** would find "Overview". None in this repository does.

## Test Strategy

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | repository check | `tools/docs-check/test/brand.test.mjs` "the README opens with the banner"; `repo.test.mjs` "the repository passes docs-check" | First image, alternative text; no finding |
| AC-2 | repository check | `brand.test.mjs` "the name is the same outlines everywhere" | After removing position and scale, the letters' paths are equal in the four files; no `<text>` holds the name |
| AC-3 | repository check | `brand.test.mjs` "every logo file is titled and self-contained" | `<title>` holds the name; no `<image>`, `<script>`, `@font-face`, `@import`, `url(` or outside `href` |
| AC-4 | repository check | `brand.test.mjs` "the link preview is 1280 × 640" | `width`, `height` and `viewBox` |
| AC-5 | component; unit | `App.test.tsx` "the header shows the mark"; "the logo links home…" (existing); `styleRules.test.ts` (existing); `contrast.test.ts` "the mark meets 3:1 on the header" | One image by role and name; brackets in `currentColor`, the passage in the brand token; the link works; no colour value in the source |
| AC-6 | unit | `kb-explorer/src/theme/favicon.test.ts` "the tab shows the mark" | The linked file is in `public/`, which Vite copies to the build, and holds the brackets and the passage; no `vite.svg` in `public/` or `index.html` |
| AC-7 | repository check | `RepositoryNeutralityTest#noOmsReferencesInRepository` (existing) | Scans every text file of the repository, SVG included |
| D4 | repository check | `brand.test.mjs` "the mark is the same drawing everywhere" | The shapes, in the four SVG files and `KbLogo.tsx` |

During implementation, a build into a temporary folder confirms AC-6 on the real output.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | The files name only Knowledge Server; AC-7 |
| P-02 | Knowledge repositories are read-only and confined | n/a | No repository is read |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | n/a | None changes |
| P-04 | Retrieval changes are measured | n/a | No retrieval change |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | See Test Strategy; each new test fails first |
| P-06 | Simplicity and dependencies | comply | No dependency; one component redrawn, one token |
| P-07 | Observability and errors | n/a | Static images |
| P-08 | Documentation follows behaviour | comply | See Knowledge Base Updates |

## Knowledge Base Updates

- `README.md`: the banner.
- `kb-explorer/README.md`, Design tokens: the brand token is for the logo only.
- `tools/docs-check/README.md`: the rules for diagrams do not cover the logo files (dark background, outlined name).
