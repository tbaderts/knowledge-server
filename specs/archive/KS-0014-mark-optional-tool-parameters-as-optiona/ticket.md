---
id: KS-0014
title: Mark optional tool parameters as optional
type: fix
status: done
awaiting:
autopilot: false
modules: [kb-server]
approvals: [proposal, design]
owner: Toni Badertscher
created: 2026-12-24
blocked_from:
blocked_reason:
---

# KS-0014 — Mark optional tool parameters as optional

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Fix the kb-server tool schemas that mark optional parameters as required: readKnowledgeBase requires anchor, offset and limit, and searchKnowledgeBase requires topK, category, status, type and tag, so agents must send placeholder values or get a validation error.

## Log

- 2026-12-24 created
- 2026-12-24 11:59 — proposal gate passed; awaiting human approval
- 2026-12-24 12:01 — proposal approved by Toni Badertscher
- 2026-12-24 12:01 — proposal → design
- 2026-12-24 12:07 — design gate passed; awaiting human approval
- 2026-12-24 12:09 — autopilot on
- 2026-12-24 12:09 — autopilot on
- 2026-12-24 12:09 — autopilot off
- 2026-12-24 12:09 — design approved by Toni Badertscher
- 2026-12-24 12:09 — design → plan
- 2026-12-24 12:10 — plan → implement
- 2026-12-24 12:14 — verify run: fail
- 2026-12-24 12:15 — verify run: pass
- 2026-12-24 12:15 — implement → verify
- 2026-12-24 12:20 — verify run: fail
- 2026-12-24 12:34 — verify run: pass
- 2026-12-24 12:34 — verify → done
- 2026-12-24 13:57 — archived
