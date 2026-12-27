# Proposal — KS-0004: Read configured front matter keys as relations

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

KS-0001 to KS-0003 made typed relations usable: `getRelatedKnowledge`, search limited to related
documents, and the relations panel in kb-explorer. All of them read one front matter key,
`relations`. A knowledge repository that existed before has none of it, and nothing happens.

Such repositories often hold the same facts already, in keys of their own. The repository this
server is run against most (about 230 documents) declares no `relations` at all, but 89 documents
name the capability they belong to in a `capability` key and its use cases list their `actors`.
Those are about 110 relations the server ignores. Copying each of them into a `relations` block
would state every fact twice and the two would drift apart.

The Goal asks for the other way: the server reads configured front matter keys as relations, with
the key names in configuration so the server itself stays repository-neutral (P-01). The existing
content then works with all three features at once.

## What Changes

All changes are additive (P-03). Without the new configuration nothing changes.

- **New configuration** `knowledge.relations.keys`: a list of front matter key names, for example
  `capability, actors` (environment: `KNOWLEDGE_RELATIONS_KEYS=capability,actors`; Docker Compose:
  `KB_RELATION_KEYS`). Empty by default.
- **For every document, each configured key that is present becomes relations** from that
  document: the relation name is the key, the targets are its value (one text, or a list of
  texts), resolved exactly like the targets of a `relations` block (path, then id, then name;
  unresolved targets are kept and marked).
- These relations are ordinary relations everywhere: `getRelatedKnowledge`, the `### Relations`
  block of `readKnowledgeBase`, `searchKnowledgeBase(relatedTo=…)`, the REST relations endpoint
  and the explorer panel.
- Documentation: READMEs, `kb-server/docs/ARCHITECTURE.md`, `.env.example`.

## Scope

### In scope

- The configuration and its use when the relation graph is built.
- Merging with a document's own `relations` block: both count; the same relation (same name, same
  target) is listed once.
- Passing the setting through Docker Compose.

### Out of scope

- **Renaming:** a relation name different from the key (for example `capability` shown as
  "belongs to"). Can be added later without breaking this configuration.
- **Keys per repository:** the list applies to all repositories.
- **Reading relations from anything but front matter** (markdown links, body text, folder
  structure).
- **Configured keys for `names`** or other metadata.
- **Changes to any knowledge repository**, including the sample repository's content, and any
  change to tool signatures or REST responses.
- **kb-explorer code:** it shows whatever relations the server returns.

## Acceptance Criteria

- **AC-1** — Given `knowledge.relations.keys` is `capability` and a document A with front matter
  `capability: "/cap.md"`, when `getRelatedKnowledge("<A>")` is called, then the answer lists the
  document `cap.md` under the relation `capability`, and `getRelatedKnowledge("<cap.md>")` lists A
  as incoming under `capability`.
- **AC-2** — Given the key `actors` is configured and a document with `actors: [/x.md, y-id]`,
  when its relations are listed, then there are two `actors` relations, one to `x.md` (by path)
  and one to the document with id `y-id`.
- **AC-3** — Given no keys are configured (the default), when the relations of the same documents
  are listed, then none of them come from `capability` or `actors`, and the answers of
  `getRelatedKnowledge` and whole-document `readKnowledgeBase` for the sample repository are
  identical to before this change.
- **AC-4** — Given the key `capability` is configured and a document with `capability: "/cap.md"`
  and `relations: { capability: [cap.md], uses: [other.md] }`, when its relations are listed, then
  `capability → cap.md` appears once and `uses → other.md` is still there.
- **AC-5** — Given a configured key whose value matches no document (`capability: "nowhere"`),
  when the document's relations are listed, then the relation is shown as unresolved with the text
  `nowhere`; and given a value that is neither text nor a list of texts (a mapping), then no
  relation is created for it, the document's other relations are unaffected and no error is
  returned.
- **AC-6** — Given the key `capability` is configured, when `searchKnowledgeBase(query,
  relatedTo="<cap.md>")` is called, then document A (which names it in `capability`) is in the
  scope and can be cited, and `GET /api/kb/documents/relations?path=<A>` lists the relation.
- **AC-7** — Given the application is started with the property
  `knowledge.relations.keys=capability,actors`, when the relation graph is built, then both keys
  are in effect; given blank entries or the entries `relations` and `names`, then those entries
  are ignored and the server starts.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server |
| Contracts (OpenAPI / Avro) | None changed. New optional configuration property. Tool and REST outputs gain relations only when the property is set. |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | none unless the property is set; then agents and kb-explorer see more relations |
| Knowledge base | `README.md`, `kb-server/README.md`, `kb-server/docs/ARCHITECTURE.md`, `.env.example`, `docker-compose.yml` |

## Open Questions

- [resolved] Is the relation name the key itself, or configurable? → assumption: the key itself
  (`capability`, `actors`). Renaming is out of scope and can be added compatibly, e.g. as
  `key=name` entries.
- [resolved] One list for all repositories, or one per repository? → assumption: one list. A key
  that a repository does not use simply never occurs there.
- [resolved] What if a configured key holds something that is not a reference, e.g. `tags`? →
  assumption: its values are kept as unresolved targets, as a `relations` block would. Choosing
  sensible keys is the operator's job; the server does not guess.
- [resolved] Does the sample repository get such keys? → assumption: no; tests use invented
  documents, and the default configuration stays empty so the sample behaves as before (AC-3).
