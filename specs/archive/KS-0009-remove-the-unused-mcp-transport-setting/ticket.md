---
id: KS-0009
title: Remove the unused MCP transport setting
type: fix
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

# KS-0009 — Remove the unused MCP transport setting

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0005. mcp.transport in application.yml and the MCP_TRANSPORT switch in run-server.sh and run-server.ps1 are not read by any code; the transport follows the Spring profile. Remove them, or wire them so they really select stdio or HTTP, and keep the documentation in step.

## Log

- 2026-12-11 created
- 2026-12-11 15:16 — autopilot on
- 2026-12-11 15:18 — proposal gate passed; awaiting human approval
- 2026-12-11 15:41 — proposal approved by Toni Badertscher
- 2026-12-11 15:41 — proposal → design
- 2026-12-11 15:43 — design → plan
- 2026-12-11 15:43 — plan → implement
- 2026-12-11 15:46 — autopilot switched off: no progress after 2 continuation prompts at stage implement
- 2026-12-11 15:47 — verify run: pass
- 2026-12-11 15:48 — implement → verify
- 2026-12-11 15:55 — verify run: pass
- 2026-12-11 15:56 — verify → done
- 2026-12-11 15:56 — autopilot off
- 2026-12-25 08:57 — archived
