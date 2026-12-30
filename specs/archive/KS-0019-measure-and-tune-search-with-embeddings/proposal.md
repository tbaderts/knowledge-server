# Proposal — KS-0019: Measure and tune search with embeddings

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Search combines keywords and embeddings, but only the keyword half is measured: `RetrievalEvalTest`
builds its index without embeddings. A change to the embedded text, the model or the fusion can make
search worse, and no test notices.

Measured by hand on 2026-12-30 on the oms knowledge base (52 golden queries, `baai/bge-m3`), embeddings
add almost nothing: hybrid search reaches MRR 0.899, keyword search alone 0.897. One reason is the
query set. Most golden queries use the words of the pages, which is where keyword search is strong.
Embeddings should help when people use other words, and that is not measured.

Two more things limit the results. Folders that are not part of the knowledge, such as `storyboards/`
in the oms repository, are indexed and take places in the result list. And a section is embedded
without its page title and parent headings, so a section "Error handling" does not say of what.

Without this ticket, search is tuned by guesswork.

## What Changes

- The retrieval eval reports recall@5 and MRR for keyword, semantic and hybrid search when an embedding
  provider is chosen for the run. Without one it measures keyword search, as today and in CI.
- A golden file can hold a second set of everyday-word queries, reported separately, and a query can
  have a `relatedTo` page, as in the MCP search.
- A knowledge repository can be configured with folders that search leaves out. Their pages can still be
  listed, opened and linked.
- Two experiments: (a) page title and heading path in front of every embedded section, (b) `names` and
  `id` in the indexed metadata of a page. Each one stays only if it meets the rule below. Otherwise the
  code stays as it is and the numbers are recorded.

### The rule for keeping an experiment

Fixed here, before any measurement. An experiment is compared with the version without it, on the oms
knowledge base with `baai/bge-m3`, 20 results per query, and the same pages and queries. It stays only
if all of these hold:

1. **Gain:** hybrid MRR on the everyday set rises by at least 0.02.
2. **No loss with embeddings:** hybrid recall@5 on both sets does not fall, and hybrid MRR on the golden
   set does not fall by more than 0.01.
3. **No loss without embeddings:** keyword recall@5 on both sets does not fall, and the sample
   repository's eval passes its unchanged floors.

The everyday set for this (about 30 queries, with the pages that answer them) is written and saved
before the first run and not changed afterwards. Experiment (b) is measured on top of the result of (a).

## Scope

### In scope

- The eval, the folder setting (with Docker Compose and `.env.example`), both experiments, and the
  documentation.
- Everyday queries for the sample repository, as an example and for the tests.

### Out of scope

- Changes in the oms repository: adding the everyday queries to its golden file and documenting the
  folder setting. They need a ticket there (listed as follow-up).
- This computer's `.env`. The requester adds the setting for `storyboards` there.
- Other tuning: fusion weights, chunk sizes, other embedding models, reranking.
- Floors for semantic and hybrid search. CI has no provider, so they could not be enforced.

## Acceptance Criteria

- **AC-1** — Given no embedding provider is chosen, when the retrieval eval runs, then it reports keyword recall@5 and MRR, applies the existing floors, says that semantic and hybrid search were not measured, and makes no network call.
- **AC-2** — Given an embedding provider is chosen, when the eval runs, then it reports recall@5 and MRR separately for keyword, semantic and hybrid search; and given the provider delivers no vector for some section or query, then the eval fails and says so instead of reporting figures.
- **AC-3** — Given a golden file with golden and everyday queries, when the eval runs, then each set has its own figures, and a low everyday result does not fail the floors of the golden set.
- **AC-4** — Given a golden query with `relatedTo`, when the eval runs, then only that page and the pages related to it can be results, as in the MCP search; and given `relatedTo` names no page or several pages, then the eval fails and names the query.
- **AC-5** — Given a repository configured to leave out a folder, when the index is built and searched in any mode, then no page of that folder is a result and none of its text is sent to the embedding provider, while the page can still be listed, opened and found as a link target.
- **AC-6** — Given the setting is empty, then every page is searched as before; and given it holds an absolute path or a path with `..`, then the server does not start and names the setting.
- **AC-7** — Given the measurements of experiment (a) are recorded, when the rule is met, then every text sent to the embedding provider for a section starts with the page title and heading path, while the displayed excerpt is unchanged; when it is not met, then the embedded text is the same as before.
- **AC-8** — Given the measurements of experiment (b) are recorded, when the rule is met, then a search for a value of `names` or `id` that occurs nowhere else finds the page; when it is not met, then the indexed metadata is the same as before.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server; `docker-compose.yml` and `.env.example` for the new setting |
| Contracts (REST / MCP) | none; no tool, parameter or response changes |
| Data (tables, migrations) | none. If (a) stays, each server embeds all its sections once more after the update; with a hosted provider this costs a little |
| Events / Kafka topics | none |
| Consumers | MCP clients and kb-explorer get different rankings if an experiment stays |
| Privacy and cost | The experiments send the oms pages and the test queries to OpenRouter, the provider already configured for them (`data-collection: deny`): one or two more full runs of about 1,500 sections |
| Knowledge base | `kb-server/README.md` (retrieval, configuration, eval), `README.md` (configuration, eval), `.env.example` |

## Open Questions

- [resolved] Does "leave out of the index" also hide the pages? → assumption: no, only search leaves them out. Pages of the bundle may link to them, and the explorer can still show them.
- [resolved] Is the folder list set on the server or in the repository? → assumption: on the server, per repository, next to its name and path. This needs no new file format.
- [resolved] What is enough gain to keep an experiment? → assumption: the rule above; the requester confirms it with this proposal.
- [resolved] Where do the everyday queries go? → assumption: in the same golden file under their own key, so that one run reports both sets.
