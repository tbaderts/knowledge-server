---
id: KS-0002
title: Limit search to related documents
type: feature
status: done
awaiting:
autopilot: false
modules: [kb-server]
approvals: [proposal]
owner: Toni Badertscher
created: 2026-12-03
blocked_from:
blocked_reason:
---

# KS-0002 — Limit search to related documents

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0001: add a relatedTo filter to searchKnowledgeBase, so a search can be limited to one entity and the documents it relates to through the typed relations from KS-0001.

## Log

- 2026-12-03 created
- 2026-12-03 11:23 — autopilot on
- 2026-12-03 11:24 — proposal gate passed; awaiting human approval
- 2026-12-03 11:26 — proposal approved by Toni Badertscher
- 2026-12-03 11:26 — proposal → design
- 2026-12-03 11:27 — design → plan
- 2026-12-03 11:27 — plan → implement
- 2026-12-03 11:31 — verify run: pass
- 2026-12-03 11:31 — implement → verify
- 2026-12-03 11:32 — verify run: pass
- 2026-12-03 11:32 — verify run: pass
- 2026-12-03 11:35 — reopened at implement: Independent review: the path restriction on the semantic retriever has no automated test (major); also scope-line wording, unresolved-only entities, schema optionality and the AC-5 proof (minor).
- 2026-12-03 11:37 — verify run: pass
- 2026-12-03 11:37 — implement → verify
- 2026-12-03 11:37 — verify → done
- 2026-12-03 11:37 — autopilot off
- 2026-12-25 08:57 — archived
