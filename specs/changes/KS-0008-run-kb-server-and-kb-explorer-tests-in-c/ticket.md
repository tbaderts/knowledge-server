---
id: KS-0008
title: Run kb-server and kb-explorer tests in CI
type: chore
status: proposal
awaiting:
autopilot: false
modules: [kb-server, kb-explorer]
approvals: []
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
