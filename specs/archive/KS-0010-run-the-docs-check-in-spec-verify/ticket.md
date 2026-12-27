---
id: KS-0010
title: Run the docs check in spec verify
type: chore
status: done
awaiting:
autopilot: false
modules: [kb-server]
approvals: [proposal]
owner: Toni Badertscher
created: 2026-12-11
blocked_from:
blocked_reason:
---

# KS-0010 — Run the docs check in spec verify

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0005. spec verify runs only ./gradlew check and npm test, so the documentation check (node tools/docs-check/docs-check.mjs and npm --prefix tools/docs-check test) is not part of the recorded evidence. Make spec verify run it, for example as a module or verify command in specs/config.json. Agents may not edit specs/config.json, so a human makes that change.

## Log

- 2026-12-11 created
- 2026-12-11 18:35 — autopilot on
- 2026-12-11 18:36 — proposal gate passed; awaiting human approval
- 2026-12-11 18:44 — proposal approved by Toni Badertscher
- 2026-12-11 18:44 — proposal → design
- 2026-12-11 18:44 — autopilot switched off: no progress after 2 continuation prompts at stage design
- 2026-12-11 18:45 — design → plan
- 2026-12-11 18:45 — plan → implement
- 2026-12-11 18:46 — blocked: T-3 needs a human: replace the "modules" object in specs/config.json with the JSON in design.md (Approach, section 3): add module docs-check (cwd tools/docs-check, verify ["node docs-check.mjs --root ../..", "npm test"]) and "impacts": ["docs-check"] on kb-server and kb-explorer. Agents may not edit that file. T-1, T-2 and T-4 are done; the only failing test is repo.test.mjs 'spec verify runs docs-check', which passes once the edit is in. Then unblock.
- 2026-12-11 18:53 — unblocked → implement
- 2026-12-11 18:53 — autopilot on
- 2026-12-11 18:53 — verify run: fail
- 2026-12-11 18:54 — verify run: pass
- 2026-12-11 18:55 — implement → verify
- 2026-12-11 18:55 — autopilot switched off: no progress after 2 continuation prompts at stage verify
- 2026-12-11 18:58 — verify run: pass
- 2026-12-11 18:58 — verify → done
- 2026-12-11 18:59 — autopilot off
- 2026-12-25 08:57 — archived
