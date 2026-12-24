---
id: KS-0015
title: Serve only documents inside the repository
type: fix
status: done
awaiting:
autopilot: false
modules: [kb-server, kb-explorer]
approvals: [proposal, design]
owner: Toni Badertscher
created: 2026-12-24
blocked_from:
blocked_reason:
---

# KS-0015 — Serve only documents inside the repository

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Fix that the server hands out files that are not documents: any file in a repository folder can be read, including .env and .git/config, and a symbolic link can lead outside the folder.

## Log

- 2026-12-24 created
- 2026-12-24 14:33 — proposal gate passed; awaiting human approval
- 2026-12-24 14:35 — proposal approved by Toni Badertscher
- 2026-12-24 14:35 — proposal → design
- 2026-12-24 14:37 — design gate passed; awaiting human approval
- 2026-12-24 15:13 — design approved by Toni Badertscher
- 2026-12-24 15:13 — design → plan
- 2026-12-24 15:14 — plan → implement
- 2026-12-24 15:19 — verify run: pass
- 2026-12-24 15:19 — implement → verify
- 2026-12-24 15:24 — reopened at implement: independent review: DEBUG log and README are inexact, two promised behaviours lack a test
- 2026-12-24 15:27 — verify run: pass
- 2026-12-24 15:27 — implement → verify
- 2026-12-24 15:29 — reopened at implement: requester decided: fix the kb-explorer Links panel in this ticket
- 2026-12-24 15:29 — set modules = kb-server, kb-explorer
- 2026-12-24 15:30 — verify run: fail
- 2026-12-24 15:32 — verify run: pass
- 2026-12-24 15:32 — implement → verify
- 2026-12-24 15:36 — verify → done
- 2026-12-24 18:24 — archived
