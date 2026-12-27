---
id: KS-0004
title: Read configured front matter keys as relations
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

# KS-0004 — Read configured front matter keys as relations

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Teach the server to read configured front matter keys as relations, with the key names in configuration so the server stays repository-neutral. Existing content such as the capability and actors keys of the OMS knowledge base then works with getRelatedKnowledge, scoped search and the kb-explorer relations panel at once, without duplicating those facts into a relations block.

## Log

- 2026-12-03 created
- 2026-12-03 12:12 — autopilot on
- 2026-12-03 12:12 — proposal gate passed; awaiting human approval
- 2026-12-03 12:13 — proposal approved by Toni Badertscher
- 2026-12-03 12:13 — proposal → design
- 2026-12-03 12:15 — design → plan
- 2026-12-03 12:15 — plan → implement
- 2026-12-03 12:18 — verify run: pass
- 2026-12-03 12:18 — implement → verify
- 2026-12-03 12:18 — Independent review by spec-reviewer started; trying the keys against a real repository meanwhile.
- 2026-12-03 12:21 — reopened at implement: Independent review: the claim that the sample answers are identical to before has no exact test (major); empty property value, HTTP route, debug log and README (minor).
- 2026-12-03 12:23 — verify run: pass
- 2026-12-03 12:23 — implement → verify
- 2026-12-03 12:23 — verify → done
- 2026-12-03 12:23 — autopilot off
- 2026-12-25 08:57 — archived
