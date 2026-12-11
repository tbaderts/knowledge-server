---
id: KS-0010
title: Run the docs check in spec verify
type: chore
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

# KS-0010 — Run the docs check in spec verify

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0005. spec verify runs only ./gradlew check and npm test, so the documentation check (node tools/docs-check/docs-check.mjs and npm --prefix tools/docs-check test) is not part of the recorded evidence. Make spec verify run it, for example as a module or verify command in specs/config.json. Agents may not edit specs/config.json, so a human makes that change.

## Log

- 2026-12-11 created
