# docs-check

Structural checks for this repository's human-facing documentation (KS-0005): the root README, the
kb-server and kb-explorer READMEs, the SVG diagrams they embed, relative links, retired terms, and
whether the READMEs still match the code (the MCP tool list and the ports).

## Usage

Requires Node.js 22 or later. It has no dependencies, so there is nothing to install.

```bash
# from the repository root
node tools/docs-check/docs-check.mjs        # check the repository
npm --prefix tools/docs-check test          # rule tests over fixtures, and the repository test
```

Options: `--root <dir>` (default: the current directory) and `--config <file>` (default:
`docs-check.config.json` next to the script).

Output is one `ERROR <file> [<RULE>]: <message>` line per finding and a summary line. The exit code
is `0` when clean, `1` on findings and `2` on a usage or configuration error. CI runs the check and
its tests in [`.github/workflows/docs.yml`](../../.github/workflows/docs.yml) on every push and pull
request. `spec verify` runs both too, as module `docs-check` in `specs/config.json` (`cwd`
`tools/docs-check`), which kb-server and kb-explorer list in `impacts`; a finding fails the ticket's
verification.

## Rules

| Rule | What it checks |
|---|---|
| `MISSING` | The root README and each `components.modules` README exist. |
| `SECTIONS` | Every required `##` section is present. The match is a case-insensitive prefix, so `## Quick start (Docker)` satisfies "Quick start". Each `root.sectionLinks` entry (`{ "License": "LICENSE" }`) also requires that section to link the file. |
| `COMPONENT-LINKS` | The root README's `## Components` section links every module in `specs/config.json` → `modules`: its `<name>/` folder or its `cwd` folder (`tools/docs-check/` for `docs-check`). |
| `SVG-COUNT` | The README embeds at least `minSvg` repository-local `.svg` files, as `![…](x.svg)` or `<img src="x.svg">`. |
| `SVG-RULES` | Every embedded SVG is well-formed XML with an `<svg>` root and a `viewBox`; has no `<script>`, `<foreignObject>`, `<image>` or `on…=` handler; uses only `#fragment` `href`s; and is legible in dark themes: its first drawn element is an opaque, full-size `<rect>`, or it has `@media (prefers-color-scheme: dark)` styles. |
| `LINKS` | Every relative link and image target in the `linkChecked` files exists. Anchors, URLs and links inside code are ignored. |
| `RETIRED` | No `retiredTerms` entry appears in a `liveDocs` file (case-insensitive, not as part of a longer name). The terms are leftovers from before this repository was split out, and the deleted `kb-server/docs/ARCHITECTURE.md`. |
| `TOOLS` | The tool names in the table under the `tools.section` heading of `tools.readme` (each row's first cell starts with a backticked name) equal the `@Tool(name = "…")` values in `tools.sources`. |
| `PORT` | For each `ports` entry, the first capture group of `pattern` in `readme` equals the first capture group of `sourcePattern` in `source`. A leading `(?m)` sets the multiline flag. A missing match is a finding. |
| `LICENSE` | The `license.file` (`LICENSE`) exists and its text equals the MIT License text with the `license.copyright` line, ignoring line endings and trailing whitespace. A finding names the first differing line. `license.spdx` must be `MIT`; anything else is a configuration error (exit 2). |

The walk skips `node_modules`, `.git`, `build`, `bin`, `dist`, `logs`, `.kb-index`, `.gradle` and
`fixtures` folders.

## Writing a diagram that passes

Diagrams are hand-written SVG in one house style. Start from an existing one such as
[`.github/readme/architecture.svg`](../../.github/readme/architecture.svg):

- a `viewBox`, `role="img"`, an `aria-label` that describes the picture, and a `<title>`;
- a white, full-size background `<rect>` as the first drawn element;
- arrowheads as `<marker>`s in `<defs>`;
- the shared palette: kb-server blue (`#2563EB` on `#DBEAFE`), kb-explorer violet (`#7C3AED` on
  `#EDE9FE`), clients slate (`#334155` on `#F1F5F9`), repositories green (`#16A34A` on `#DCFCE7`),
  optional parts dashed;
- no external fonts, images or links.

Root diagrams live in `.github/readme/`, component diagrams in `<component>/docs/images/`.

The logo files in `.github/readme/` (`banner.svg`, `logo-*.svg`, `link-preview.svg`) are not diagrams: they
have their own colours, and the name is drawn as outlines. `test/brand.test.mjs` checks them.
