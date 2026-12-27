---
id: KS-0001
title: Add semantic capabilities to knowledge server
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

# KS-0001 — Add semantic capabilities to knowledge server

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

this ticket is about adding a semantic layer or semantic capabilities to knowledge server.

## Log

- 2026-12-03 created
- 2026-12-03 10:07 — Requester added scope context: not RCA-specific; no full ontology or object graph, augment the knowledge server with additional capabilities (how services relate, which runbooks exist and how they relate to common use cases). Prior analysis saved in references/semantic-layer-for-rca.md. Goal text in ticket.md still to be extended by the requester.
- 2026-12-03 10:08 — autopilot on
- 2026-12-03 10:09 — proposal gate passed; awaiting human approval
- 2026-12-03 10:14 — proposal approved by Toni Badertscher
- 2026-12-03 10:14 — proposal → design
- 2026-12-03 10:17 — design → plan
- 2026-12-03 10:17 — plan → implement
- 2026-12-03 10:28 — blocked: RepositoryNeutralityTest (the P-01 guard in ./gradlew check) fails, and did so before this ticket: it scans the whole repository and finds the name of the repository the spec workflow was installed from in committed files under specs/ (specs/README.md, specs/project.md, specs/templates/*, specs/tools/*, from commit a90968b), plus the same template text in this ticket's proposal.md, tasks.md and verification.md. All other 184 kb-server tests pass, including every test for this ticket. Tasks T-10 and T-11 and AC-10 need that test green. I did not change the test or the spec engine files, because that would alter a policy guard. Decision needed: (a) let RepositoryNeutralityTest skip the specs/ folder, since P-01 is about kb-server and kb-explorer (my recommendation), or (b) reword the spec engine files and templates at their source and reinstall. Add the choice with spec note, then unblock.
- 2026-12-03 10:38 — unblocked → implement
- 2026-12-03 11:07 — Requester decision (asked in the session after the unblock): RepositoryNeutralityTest skips the top-level specs/ folder; P-01 covers kb-server and kb-explorer, specs/ is workflow tooling.
- 2026-12-03 11:08 — verify run: pass
- 2026-12-03 11:08 — implement → verify
- 2026-12-03 11:08 — verify run: pass
- 2026-12-03 11:10 — verify: automated evidence PASS (185 tests); verification.md drafted; waiting for the spec-reviewer agent's findings before the verdict.
- 2026-12-03 11:16 — verify run: pass
- 2026-12-03 11:16 — verify → done
- 2026-12-03 11:16 — autopilot off
- 2026-12-25 08:57 — archived
