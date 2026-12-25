---
id: KS-0016
title: Keep reads working despite a malformed link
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

# KS-0016 — Keep reads working despite a malformed link

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Fix that one malformed link in one document, such as [x](100%.md), breaks whole-document reads of every document over MCP.

## Log

- 2026-12-24 created
- 2026-12-24 14:33 — proposal gate passed; awaiting human approval
- 2026-12-24 14:35 — proposal approved by Toni Badertscher
- 2026-12-24 14:35 — proposal → design
- 2026-12-24 15:20 — design gate passed; awaiting human approval
- 2026-12-24 15:24 — design approved by Toni Badertscher
- 2026-12-24 15:24 — design → plan
- 2026-12-24 15:28 — plan → implement
- 2026-12-24 18:30 — verify run: pass
- 2026-12-24 18:30 — implement → verify
- 2026-12-24 18:36 — reopened at implement: independent review: a malformed target can collide with a real path; inexact comments and README
- 2026-12-24 18:38 — verify run: pass
- 2026-12-24 18:38 — implement → verify
- 2026-12-24 18:38 — verify → done
- 2026-12-25 08:19 — archived
