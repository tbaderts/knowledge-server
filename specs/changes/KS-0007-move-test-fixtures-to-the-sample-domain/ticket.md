---
id: KS-0007
title: Move test fixtures to the sample domain
type: refactor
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

# KS-0007 — Move test fixtures to the sample domain

<!-- This file belongs to the requester and the spec CLI. Agents change state only through
     `node specs/tools/spec.mjs …`; the hooks block direct edits. -->

## Goal

Follow-up of KS-0005. Test fixtures in both modules still use order and trading examples from the OMS repository (kb-explorer: App.test.tsx, okf/fixtures.ts, DocumentViewer.test.tsx; kb-server: DocumentRepositoryTest, FrontMatterTest, OkfMetadataTest, SectionChunkerTest), and cockpit.yaml cites an OMS ticket id. Move the fixtures to the lending-library sample domain of examples/sample-knowledge, as P-01 asks, without weakening what the tests assert, and remove the foreign ticket id from cockpit.yaml.

## Log

- 2026-12-11 created
