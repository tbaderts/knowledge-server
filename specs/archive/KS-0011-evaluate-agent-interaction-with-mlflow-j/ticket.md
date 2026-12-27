---
id: KS-0011
title: Evaluate agent interaction with MLflow judges
type: feature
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

# KS-0011 — Evaluate agent interaction with MLflow judges

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

For knowledge-server (kb-server), set up MLflow (https://github.com/mlflow/mlflow) with evals and judges to be able to better test and evaluate agent to knowledge-server interaction.

## Log

- 2026-12-11 created
- 2026-12-11 12:14 — autopilot on
- 2026-12-11 12:15 — proposal gate passed; awaiting human approval
- 2026-12-11 12:22 — proposal approved by Toni Badertscher
- 2026-12-11 12:22 — proposal → design
- 2026-12-11 12:27 — design → plan
- 2026-12-11 12:28 — plan → implement
- 2026-12-11 12:44 — verify run: pass
- 2026-12-11 12:44 — implement → verify
- 2026-12-11 12:47 — reopened at implement: Independent review: ClaudeAgent has no offline test (major); SDK errors drop partial tool calls; scorers count failed reads; --limit not validated; README Configuration misses MLFLOW_PORT.
- 2026-12-11 12:52 — verify run: pass
- 2026-12-11 12:52 — implement → verify
- 2026-12-11 12:53 — verify → done
- 2026-12-11 12:53 — autopilot off
- 2026-12-25 08:57 — archived
