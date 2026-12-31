# Tasks — KS-0023: Give Knowledge Server its own logo and banner

> **Stage 3 of 3 — the executable plan.** The implement stage works top to bottom and ticks each
> box only when its `verify:` check passes.

## Tasks

- [x] **T-1** Add the banner, the two logo files and the link preview, with the checks on them written first (AC-2, AC-3, AC-4)
  - files: tools/docs-check/test/brand.test.mjs, .github/readme/banner.svg, logo-dark.svg, logo-light.svg, link-preview.svg
  - verify: `node --test --test-name-pattern="same outlines|self-contained|1280" tools/docs-check/test/brand.test.mjs` passes
- [x] **T-2** Open the README with the banner, test first (AC-1)
  - files: README.md, tools/docs-check/test/brand.test.mjs
  - verify: `node --test --test-name-pattern="README opens" tools/docs-check/test/brand.test.mjs` passes and `node tools/docs-check/docs-check.mjs` exits 0
- [x] **T-3** Draw the mark in kb-explorer's header with a brand token, tests first (AC-5)
  - files: kb-explorer/src/components/KbLogo.tsx, src/theme/tokens.css, src/theme/contrast.test.ts, src/App.test.tsx, tools/docs-check/test/brand.test.mjs
  - verify: in kb-explorer `npx vitest run src/App.test.tsx` and `node --test src/theme/*.test.ts` pass; `node --test tools/docs-check/test/brand.test.mjs` passes
- [x] **T-4** Show the simplified mark in the browser tab and delete the Vite and React logos, test first (AC-6)
  - files: kb-explorer/index.html, public/favicon.svg, public/vite.svg, src/assets/react.svg, src/theme/favicon.test.ts
  - verify: in kb-explorer `node --test src/theme/favicon.test.ts` passes, and a build into a temporary folder holds `favicon.svg` and no `vite.svg`
- [x] **T-5** Update the READMEs of kb-explorer and docs-check, and check that no file names a particular repository (AC-7)
  - files: kb-explorer/README.md, tools/docs-check/README.md
  - verify: `node tools/docs-check/docs-check.mjs` exits 0 and in kb-server `./gradlew test --tests io.kbserver.RepositoryNeutralityTest` passes
- [x] **T-6** Run the policy check
  - verify: `node specs/tools/spec.mjs check` exits 0

## Notes

- Added at the verify stage, from the code review: `minSvg` 3 in `tools/docs-check/docs-check.config.json` and its test (see design.md).
