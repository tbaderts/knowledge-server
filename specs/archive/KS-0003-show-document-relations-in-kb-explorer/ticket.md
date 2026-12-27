---
id: KS-0003
title: Show document relations in kb-explorer
type: feature
status: done
awaiting:
autopilot: false
modules: [kb-server, kb-explorer]
approvals: [proposal]
owner: Toni Badertscher
created: 2026-12-03
blocked_from:
blocked_reason:
---

# KS-0003 — Show document relations in kb-explorer

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0001: show the typed relations of a document (and its names) in kb-explorer, with the REST endpoint that needs.

## Log

- 2026-12-03 created
- 2026-12-03 11:39 — autopilot on
- 2026-12-03 11:40 — set modules = kb-server, kb-explorer
- 2026-12-03 11:40 — proposal gate passed; awaiting human approval
- 2026-12-03 11:45 — proposal approved by Toni Badertscher
- 2026-12-03 11:45 — proposal → design
- 2026-12-03 11:46 — design → plan
- 2026-12-03 11:47 — plan → implement
- 2026-12-03 11:51 — verify run: pass
- 2026-12-03 11:51 — implement → verify
- 2026-12-03 11:51 — Independent review by spec-reviewer started; verification.md follows when it reports.
- 2026-12-03 11:54 — reopened at implement: Independent review: relations could be requested twice per document, names not shown for documents without an OKF type (major); labelling, truncation and a test gap (minor).
- 2026-12-03 11:56 — verify run: pass
- 2026-12-03 11:56 — implement → verify
- 2026-12-03 11:56 — verify → done
- 2026-12-03 11:56 — autopilot off
- 2026-12-25 08:57 — archived
