---
type: Specification
title: "Reservations"
description: "How members queue for items with no copy available, and how holds are set aside and expire."
tags: [reservations, holds, queue]
status: stable
version: "1.0"
id: reservations
relations:
  dependsOn: [catalogue, membership]
---
# Reservations

A member who finds no available copy of an item can join the waiting queue for it.

## Queue order

Reservations are served first come, first served per item, not per copy. A member may hold at most
five reservations at a time, whatever their [tier](membership.md).

## Holds

When a copy is returned and the item has a queue, the copy is set aside as a **hold** for the first
member in the queue, who is notified by email.

- The hold is kept for **3 days**. If the member does not collect it, the hold expires, the member
  leaves the queue and the copy goes to the next member.
- Collecting a hold creates an ACTIVE loan (see [Loan Lifecycle](loan-lifecycle.md)).

## Cancelling

A member can cancel a reservation at any time, including while a hold is waiting.
