---
id: KS-0009
title: Remove the unused MCP transport setting
type: fix
status: proposal
awaiting:
autopilot: false
modules: [kb-server]
approvals: []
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
