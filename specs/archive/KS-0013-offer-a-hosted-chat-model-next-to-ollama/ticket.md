---
id: KS-0013
title: Offer a hosted chat model next to Ollama
type: feature
status: done
awaiting:
autopilot: false
modules: [kb-server, kb-explorer]
approvals: [proposal]
owner: Toni Badertscher
created: 2026-12-15
blocked_from:
blocked_reason:
---

# KS-0013 — Offer a hosted chat model next to Ollama

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

lets go with 3. we can try first using ollama with qwen3:4b, I will also create an API key for claude code

## Log

- 2026-12-15 created
- 2026-12-15 15:44 — autopilot on
- 2026-12-15 15:44 — proposal gate passed; awaiting human approval
- 2026-12-15 15:47 — proposal approved by Toni Badertscher
- 2026-12-15 15:47 — proposal → design
- 2026-12-15 15:49 — design → plan
- 2026-12-15 15:49 — plan → implement
- 2026-12-15 16:03 — verify run: pass
- 2026-12-15 16:03 — implement → verify
- 2026-12-15 16:09 — reopened at proposal: Benchmark: qwen3:4b (Qwen3-4B-2507, always thinking) ignores think=false and writes its reasoning into the answer. AC-5's 'thinking off' default must change: leave thinking to the model by default.
- 2026-12-15 16:10 — proposal gate passed; awaiting human approval
- 2026-12-15 16:12 — proposal approved by Toni Badertscher
- 2026-12-15 16:12 — proposal → design
- 2026-12-15 16:12 — design → plan
- 2026-12-15 16:12 — plan → implement
- 2026-12-15 16:14 — verify run: pass
- 2026-12-15 16:14 — implement → verify
- 2026-12-15 16:15 — verify → done
- 2026-12-15 16:15 — autopilot off
- 2026-12-25 08:57 — archived
