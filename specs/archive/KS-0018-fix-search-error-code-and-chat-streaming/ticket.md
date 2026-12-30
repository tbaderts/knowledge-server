---
id: KS-0018
title: Fix search, error code and chat streaming bugs
type: fix
status: done
awaiting:
autopilot: false
modules: [kb-server, kb-explorer]
approvals: [proposal, design]
owner: Toni Badertscher
created: 2026-12-30
blocked_from:
blocked_reason:
---

# KS-0018 — Fix search, error code and chat streaming bugs

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Fix the four bugs found when testing the Docker stack on 2026-12-30 with OpenRouter embeddings (baai/bge-m3) and Anthropic chat (claude-sonnet-5-5) on the OMS knowledge base (285 documents, 1493 sections):

1. Short result lists miss good pages. Hybrid search for 'preventing two users changing an order at once' ranks architecture/patterns/transaction-handling.md 3rd with topK=20 and topK=50, but leaves it out with topK=5, the MCP default. Asking for fewer results should return the top of the same ranking. Probable cause, not confirmed: the candidate pool, max(50, topK * 10) in KnowledgeIndexService, is smaller for a short list.

2. The REST API answers wrong error codes. documents/read and documents/sections answer 500 for a document that does not exist or a path outside the repositories; it should be 404. search/semantic with topK=-1 answers 500; it should be 400. kb-explorer also repeats the request for a missing document several times.

3. kb-explorer shows '20 documents for ...' above search results, but it counts sections, and one document can appear several times. The text should say what it counts.

4. Chat answers do not stream with the Anthropic provider. A 200-word answer came as 107 events, nearly all within 0.1 seconds after a 10-second wait, also when kb-server is called directly. The text should appear while the model writes it. KnowledgeChatService passes each piece on as it arrives, so the cause is probably below it, in the client library; not confirmed.

## Log

- 2026-12-30 created
- 2026-12-30 07:30 — autopilot on
- 2026-12-30 07:31 — autopilot on
- 2026-12-30 07:37 — proposal gate passed; awaiting human approval
- 2026-12-30 07:41 — proposal approved by Toni Badertscher
- 2026-12-30 07:41 — proposal → design
- 2026-12-30 07:42 — design gate passed; awaiting human approval
- 2026-12-30 07:42 — design approved by Toni Badertscher
- 2026-12-30 07:42 — design → plan
- 2026-12-30 07:43 — plan → implement
- 2026-12-30 07:53 — implement → verify
- 2026-12-30 08:05 — verify run: fail
- 2026-12-30 08:07 — verify run: pass
- 2026-12-30 08:08 — verify → done
- 2026-12-30 08:08 — autopilot off
- 2026-12-30 10:31 — archived
