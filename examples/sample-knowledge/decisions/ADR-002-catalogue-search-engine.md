---
type: Decision
title: "ADR-002: Embedded full-text index for catalogue search"
description: "Catalogue search uses an embedded full-text index rather than a separate search cluster, because the catalogue is small."
tags: [adr, search, catalogue]
status: stable
version: "1.0"
relations:
  decides: [/concepts/catalogue.md]
---
# ADR-002: Embedded full-text index for catalogue search

## Context

Members search the [catalogue](../concepts/catalogue.md) by title, author, subject and ISBN. The
catalogue has about 80,000 items, and the library has no team to operate a search cluster.

## Decision

Use an embedded full-text index inside the catalogue service, rebuilt nightly and updated on each
catalogue change. Rejected: a hosted search cluster, which costs more to run than the whole
catalogue service for a data set that fits in memory.

## Consequences

- Search runs in the same process; no network hop and no cluster to operate.
- Ranking tweaks need a release of the catalogue service.
