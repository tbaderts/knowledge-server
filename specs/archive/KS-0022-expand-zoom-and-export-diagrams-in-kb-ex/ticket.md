---
id: KS-0022
title: Expand, zoom and export diagrams in kb-explorer
type: feature
status: done
awaiting:
autopilot: false
modules: [kb-explorer]
approvals: [proposal, design]
owner: Toni Badertscher
created: 2026-12-30
blocked_from:
blocked_reason:
---

# KS-0022 — Expand, zoom and export diagrams in kb-explorer

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

another useful enhancement would be the ability to expand/zoom diagrams in kb-explorer, as they are otherwise hard to read. as an optional item, export to svg

## Log

- 2026-12-30 created
- 2026-12-30 12:40 — proposal gate passed; awaiting human approval
- 2026-12-30 12:40 — proposal approved by Toni Badertscher
- 2026-12-30 12:40 — proposal → design
- 2026-12-30 12:49 — design gate passed; awaiting human approval
- 2026-12-30 12:54 — design approved by Toni Badertscher
- 2026-12-30 12:54 — design → plan
- 2026-12-30 12:55 — plan → implement
- 2026-12-30 13:04 — implement → verify
- 2026-12-30 13:36 — reopened at design: The code review showed that drawing a diagram again with text labels gives a file that differs from the page (lost > signs, invisible titles, labels outside their shapes). The export should convert the page's own drawing instead.
- 2026-12-30 13:36 — design gate passed; awaiting human approval
- 2026-12-30 17:08 — design approved by Toni Badertscher
- 2026-12-30 17:08 — design → plan
- 2026-12-30 17:10 — plan → implement
- 2026-12-30 17:20 — implement → verify
- 2026-12-30 17:54 — verify run: pass
- 2026-12-30 17:56 — verify → done
- 2026-12-30 20:24 — archived
