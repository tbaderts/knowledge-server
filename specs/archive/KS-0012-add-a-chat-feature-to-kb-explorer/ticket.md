---
id: KS-0012
title: Add a chat feature to kb-explorer
type: feature
status: done
awaiting:
autopilot: false
modules: [kb-explorer, kb-server]
approvals: [proposal]
owner: Toni Badertscher
created: 2026-12-15
blocked_from:
blocked_reason:
---

# KS-0012 — Add a chat feature to kb-explorer

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

lets add a chat feature in kb-explorer similar to the one in developer cockpit

## Log

- 2026-12-15 created
- 2026-12-15 14:41 — autopilot on
- 2026-12-15 14:42 — proposal gate passed; awaiting human approval
- 2026-12-15 14:56 — proposal approved by Toni Badertscher
- 2026-12-15 14:56 — proposal → design
- 2026-12-15 14:59 — design → plan
- 2026-12-15 14:59 — plan → implement
- 2026-12-15 15:12 — verify run: pass
- 2026-12-15 15:12 — implement → verify
- 2026-12-15 15:13 — reopened at implement: End-to-end check against Ollama (gemma4:e4b): OllamaChatModel casts the prompt options to OllamaChatOptions, so the generic ToolCallingChatOptions fail with a ClassCastException. Build the step options from the model's own default options (mutate) instead.
- 2026-12-15 15:15 — implement → verify
- 2026-12-15 15:17 — verify run: pass
- 2026-12-15 15:18 — verify run: pass
- 2026-12-15 15:19 — verify → done
- 2026-12-15 15:19 — autopilot off
- 2026-12-25 08:57 — archived
