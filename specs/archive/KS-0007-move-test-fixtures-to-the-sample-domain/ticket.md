---
id: KS-0007
title: Move test fixtures to the sample domain
type: refactor
status: done
awaiting:
autopilot: false
modules: [kb-server, kb-explorer]
approvals: [proposal]
owner: Toni Badertscher
created: 2026-12-11
blocked_from:
blocked_reason:
---

# KS-0007 — Move test fixtures to the sample domain

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0005. Test fixtures in both modules still use order and trading examples from the OMS repository (kb-explorer: App.test.tsx, okf/fixtures.ts, DocumentViewer.test.tsx; kb-server: DocumentRepositoryTest, FrontMatterTest, OkfMetadataTest, SectionChunkerTest), and cockpit.yaml cites an OMS ticket id. Move the fixtures to the lending-library sample domain of examples/sample-knowledge, as P-01 asks, without weakening what the tests assert, and remove the foreign ticket id from cockpit.yaml.

## Log

- 2026-12-11 created
- 2026-12-11 11:58 — autopilot on
- 2026-12-11 11:59 — proposal gate passed; awaiting human approval
- 2026-12-11 12:01 — proposal approved by Toni Badertscher
- 2026-12-11 12:01 — proposal → design
- 2026-12-11 12:04 — design → plan
- 2026-12-11 12:04 — plan → implement
- 2026-12-11 12:06 — reopened at proposal: AC-1 scans the shared spec-engine skills (.claude/skills/spec-*/SKILL.md), and spec-propose's argument hint has the example id SPEC-0003. Those files are installed unchanged from the engine, like specs/, so AC-1 must exclude them; this needs re-approval.
- 2026-12-11 12:06 — proposal gate passed; awaiting human approval
- 2026-12-11 12:14 — proposal approved by Toni Badertscher
- 2026-12-11 12:14 — proposal → design
- 2026-12-11 12:14 — design → plan
- 2026-12-11 12:14 — plan → implement
- 2026-12-11 12:16 — blocked: Needs a human decision: this session was asked to run KS-0011 only. KS-0007 has uncommitted work in the tree (possibly another session), so it was not taken over. Unblock and run /spec-run KS-0007 to continue it.
- 2026-12-11 12:20 — verify run: pass
- 2026-12-11 12:22 — unblocked → implement
- 2026-12-11 12:53 — autopilot switched off: no progress after 2 continuation prompts at stage implement
- 2026-12-11 13:49 — implement → verify
- 2026-12-11 13:50 — verify run: pass
- 2026-12-11 13:56 — verify run: pass
- 2026-12-11 13:57 — verify → done
- 2026-12-11 13:57 — autopilot off
- 2026-12-25 08:57 — archived
