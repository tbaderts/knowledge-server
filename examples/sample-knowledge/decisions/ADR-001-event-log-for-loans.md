---
type: Decision
title: "ADR-001: Record loans in an append-only event log"
description: "Every loan state change is appended to an event log instead of updating rows in place, for audit and dispute handling."
tags: [adr, loans, audit, event-log]
status: stable
version: "1.0"
relations:
  decides: [loan-lifecycle]
---
# ADR-001: Record loans in an append-only event log

## Context

Members dispute late fees ("I returned it on time"). With loans stored as a single row updated in
place, staff could not show when a loan changed state or who changed it.

## Decision

Every change to a loan (checkout, renewal, overdue, return, lost) is appended to an event log with
a timestamp, the acting staff member or system job, and the resulting state. The current state of a
loan is derived from its events (see [Loan Lifecycle](../concepts/loan-lifecycle.md)).

## Consequences

- Fee disputes are settled from the log.
- Reports on borrowing history need no extra tables.
- Correcting a mistake means appending a compensating event, never editing one.
