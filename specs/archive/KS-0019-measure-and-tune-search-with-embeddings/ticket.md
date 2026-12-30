---
id: KS-0019
title: Measure and tune search with embeddings
type: feature
status: done
awaiting:
autopilot: false
modules: [kb-server]
approvals: [proposal, design]
owner: Toni Badertscher
created: 2026-12-30
blocked_from:
blocked_reason:
---

# KS-0019 — Measure and tune search with embeddings

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Measure search quality with embeddings, then tune search with those measurements.

State on 2026-12-30, measured through the REST API on the OMS knowledge base (52 golden queries, baai/bge-m3 through OpenRouter, topK=20): keyword recall@5 1.000 and MRR 0.897; semantic 0.962 and 0.797; hybrid 1.000 and 0.899. On these queries the embeddings add almost nothing, and the golden queries mostly use the words of the pages. RetrievalEvalTest measures keyword search only.

1. Extend the retrieval evaluation to semantic and hybrid search and to relatedTo per query, with figures per search mode. It must still run without an embedding provider, as in CI. Support a set of everyday-word queries next to the golden queries, reported separately.
2. Let a repository leave folders out of the index. The OMS storyboards/ folder is not part of its knowledge bundle, but its pages show up in results.
3. Try the page title and heading path in front of every embedded section, and keep it only if the evaluation of point 1 shows a gain.
4. Try including names and id in the indexed metadata of a page, with the same condition.

Depends on KS-0018, whose first bug changes the ranking of short result lists.

## Log

- 2026-12-30 created
- 2026-12-30 08:09 — autopilot on
- 2026-12-30 08:10 — proposal gate passed; awaiting human approval
- 2026-12-30 08:10 — proposal approved by Toni Badertscher
- 2026-12-30 08:10 — proposal → design
- 2026-12-30 08:11 — design gate passed; awaiting human approval
- 2026-12-30 08:11 — design approved by Toni Badertscher
- 2026-12-30 08:11 — design → plan
- 2026-12-30 08:11 — plan → implement
- 2026-12-30 08:30 — implement → verify
- 2026-12-30 08:45 — verify run: pass
- 2026-12-30 08:48 — verify → done
- 2026-12-30 08:48 — autopilot off
- 2026-12-30 10:31 — archived
