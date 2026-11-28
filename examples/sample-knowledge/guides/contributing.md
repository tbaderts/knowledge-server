---
type: Guide
title: "Contributing to the Knowledge Base"
description: "How to add or change a page: front matter fields, where pages go, and how links and the log are kept."
tags: [contributing, how-to, front-matter]
status: draft
version: "0.5"
---
# Contributing to the Knowledge Base

## Front matter

Every page starts with YAML front matter: `type`, `title`, `description`, `tags`, `status`
(`draft`, `stable` or `deprecated`) and `version`. The description is one sentence; search shows it.

## Where pages go

- `concepts/` — what the library does and the rules it follows.
- `decisions/` — architecture decision records, numbered `ADR-nnn`.
- `guides/` — step-by-step how-to pages.

## Links and the log

Link related pages with relative links. Record every notable change as a dated entry in
`log.md`. When a page moves, list its former path under `aliases` so old links still resolve.
