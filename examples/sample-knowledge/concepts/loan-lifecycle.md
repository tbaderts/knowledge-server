---
type: Specification
title: "Loan Lifecycle"
description: "The states a loan moves through, from checkout to return, and the rules for each transition."
tags: [loans, lifecycle, state-machine]
status: stable
version: "1.2"
id: loan-lifecycle
names: [Loans, Borrowing]
relations:
  dependsOn: [catalogue, membership]
---
# Loan Lifecycle

A loan lends one copy of an item to one member for a fixed period. Every change of state is
recorded in the loan event log (see [ADR-001](../decisions/ADR-001-event-log-for-loans.md)).

## States

| State | Meaning |
|---|---|
| ACTIVE | The member holds the copy and the due date has not passed. |
| OVERDUE | The due date has passed and the copy has not been returned. |
| RETURNED | The copy was checked back in. Terminal. |
| LOST | The member or staff declared the copy lost. Terminal; a replacement charge applies. |

## Transitions

- **Checkout** creates an ACTIVE loan. It is refused when the member has reached the borrowing
  limit of their [tier](membership.md) or has unpaid [late fees](late-fees.md) above the threshold.
- **Due date passes**: a nightly job moves ACTIVE loans past their due date to OVERDUE.
- **Return**: ACTIVE or OVERDUE becomes RETURNED. Returning an OVERDUE loan settles its late fee.
- **Renew**: an ACTIVE loan gets a new due date (see [Renewing a Loan](../guides/renewals.md)).
  OVERDUE loans cannot be renewed.
- **Declare lost**: ACTIVE or OVERDUE becomes LOST.

## Loan period

The loan period depends on the item type: 21 days for books, 14 days for audiobooks and 7 days for
magazines. A copy with a waiting [reservation](reservations.md) is lent for 14 days at most.
