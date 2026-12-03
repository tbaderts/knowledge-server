---
type: Specification
title: "Late Fees"
description: "How fines accrue on overdue loans, the grace period, caps and the borrowing block threshold."
tags: [fees, fines, overdue]
status: stable
version: "1.1"
id: late-fees
names: [Fines]
relations:
  dependsOn: [loan-lifecycle]
---
# Late Fees

An overdue loan accrues a daily fine until the copy is returned or declared lost.

## Calculation

- **Grace period:** no fine for the first 2 days after the due date.
- **Daily rate:** 0.25 per day for books and audiobooks, 0.10 per day for magazines.
- **Cap:** the fine for one loan never exceeds the item's replacement cost.

Children's memberships (see [Membership](membership.md)) accrue no late fees.

## Blocking

A member whose unpaid fines exceed **5.00** cannot check out new loans or renew existing ones until
they pay. Returns are always accepted.

## Lost items

When a loan is declared LOST the accrued fine is replaced by the replacement charge.
