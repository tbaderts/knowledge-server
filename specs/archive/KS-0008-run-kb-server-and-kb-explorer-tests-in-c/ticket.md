---
id: KS-0008
title: Run kb-server and kb-explorer tests in CI
type: chore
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

# KS-0008 — Run kb-server and kb-explorer tests in CI

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0005. CI (.github/workflows) only runs the documentation check. Add GitHub Actions jobs that run ./gradlew check in kb-server and npm ci and npm test in kb-explorer on every push and pull request, so a failing test fails the build.

## Log

- 2026-12-11 created
- 2026-12-11 14:24 — autopilot on
- 2026-12-11 14:26 — proposal gate passed; awaiting human approval
- 2026-12-11 14:27 — proposal approved by Toni Badertscher
- 2026-12-11 14:27 — proposal → design
- 2026-12-11 14:28 — design → plan
- 2026-12-11 14:28 — plan → implement
- 2026-12-11 14:38 — reopened at proposal: The Linux Docker run (AC-2) fails: KnowledgeBaseToolsTest$Unchanged#searchWithoutRelatedToIsUnchanged ranks two tied hits in the other order. The index is built in file-system walk order (findAllDocFiles is unsorted), so BM25 ties differ between Windows and Linux. Fixing it changes kb-server runtime code, which the approved proposal excluded, so the scope needs re-approval.
- 2026-12-11 14:38 — proposal gate passed; awaiting human approval
- 2026-12-11 14:42 — proposal approved by Toni Badertscher
- 2026-12-11 14:42 — proposal → design
- 2026-12-11 14:43 — design → plan
- 2026-12-11 14:43 — plan → implement
- 2026-12-11 14:54 — verify run: pass
- 2026-12-11 14:54 — implement → verify
- 2026-12-11 14:55 — autopilot switched off: no progress after 2 continuation prompts at stage verify
- 2026-12-11 14:57 — autopilot on
- 2026-12-11 15:02 — verify run: pass
- 2026-12-11 15:03 — verify run: pass
- 2026-12-11 15:03 — verify → done
- 2026-12-11 15:03 — autopilot off
- 2026-12-25 08:57 — archived
