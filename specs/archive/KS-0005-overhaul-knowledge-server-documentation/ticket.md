---
id: KS-0005
title: Overhaul knowledge-server documentation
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

# KS-0005 — Overhaul knowledge-server documentation

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

knowledge-server documentation needs the same cleanup the OMS got in OMS SPEC-0117. README.md is what people see on GitHub: give it a professional look with vector graphics (SVG) for the architecture and the request flow. kb-server and kb-explorer each get a README that describes their purpose, architecture, core features, how to run them and their configuration, with an SVG diagram. Fold whatever is still true in kb-server/docs/ARCHITECTURE.md into those READMEs, then delete it. Remove outdated information everywhere: leftovers from the move out of the OMS repository (oms-mcp-server, oms-kb-explorer, searchOrders, OMS-specific wording), and anything that no longer matches the code. Check the structure in CI, as OMS tools/docs-check does.

## Log

- 2026-12-11 created
- 2026-12-11 10:49 — autopilot on
- 2026-12-11 10:51 — proposal gate passed; awaiting human approval
- 2026-12-11 11:20 — proposal approved by Toni Badertscher
- 2026-12-11 11:20 — proposal → design
- 2026-12-11 11:22 — design → plan
- 2026-12-11 11:23 — plan → implement
- 2026-12-11 11:35 — verify run: pass
- 2026-12-11 11:35 — implement → verify
- 2026-12-11 11:36 — autopilot switched off: no progress after 2 continuation prompts at stage verify
- 2026-12-11 11:41 — verify run: pass
- 2026-12-11 11:41 — verify → done
- 2026-12-11 11:41 — autopilot off
- 2026-12-25 08:57 — archived
