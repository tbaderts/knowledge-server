---
type: Specification
title: "Catalogue"
description: "Items and copies: how titles are described, identified by ISBN or ISSN, and tracked by barcode."
tags: [catalogue, items, copies, isbn]
status: stable
version: "1.0"
id: catalogue
---
# Catalogue

The catalogue lists every **item** the library offers and every **copy** it owns.

## Items

An item is a title: a book or audiobook identified by its ISBN, or a magazine issue identified by
its ISSN and issue number. Items carry a title, authors, subjects and a replacement cost.

## Copies

A copy is one instance of an item, identified by a barcode label. A copy is either on the shelf,
on loan, on hold for a [reservation](reservations.md), in repair or withdrawn.

## Search

Members search the catalogue by title, author, subject or ISBN. The search engine choice is
recorded in [ADR-002](../decisions/ADR-002-catalogue-search-engine.md).
