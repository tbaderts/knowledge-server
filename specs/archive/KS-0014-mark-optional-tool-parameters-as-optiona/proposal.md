# Proposal — KS-0014: Mark optional tool parameters as optional

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

kb-server's MCP tool schemas say that some optional parameters are required. KS-0011's evaluation
harness found this, and it is still so in the current code:

| Tool | Really required | Wrongly listed as required |
|---|---|---|
| `searchKnowledgeBase` | `query` | `topK`, `category`, `status`, `type`, `tag` |
| `readKnowledgeBase` | `path` | `anchor`, `offset`, `limit` |

The code already handles each of these eight parameters being absent, and the kb-server README
documents the search ones as optional (`topK?`, `category?`, …). Only the published schema is wrong:
the eight parameters carry no "not required" marking, while later additions such as `repository`
and `relatedTo` do.

Every MCP client that follows the schema is affected. An agent has to invent placeholder values, or
its call fails validation. A made-up filter value can also silently narrow a search. The
harness itself sends an empty `anchor`, `offset` 0 and a large `limit` just to read a document
(`tools/agent-evals/agent_evals/kb.py`). If we do nothing, every assistant keeps paying that cost on
the two tools it uses most.

## What Changes

- The input schema of `searchKnowledgeBase` lists only `query` as required.
- The input schema of `readKnowledgeBase` lists only `path` as required.
- The eight parameters get a short description each in the schema, as the other optional
  parameters already have.
- Calls that leave the parameters out are accepted and use the existing defaults.
- Nothing is breaking: tool names, parameter names, types and meaning stay the same, and calls that
  send all parameters, placeholders included, keep working.

## Scope

### In scope

- The schemas of `searchKnowledgeBase` and `readKnowledgeBase`.
- A test that fixes the required parameters of every kb-server tool, so that a parameter added
  later without the marking is noticed.
- `kb-server/README.md`, where it describes the two tools' parameters.
- The comment in `tools/agent-evals/agent_evals/kb.py` that says every parameter is required, which
  this change makes untrue.

### Out of scope

- Changing defaults, limits, filters, ranking or the text the tools return.
- Changing what the evaluation harness sends. Its call stays valid, also against older servers.
- Measuring the effect on agents with the harness: it needs an API key and a live run.
- `getKnowledgeBaseOverview`, `getRelatedKnowledge` and `ping`, whose schemas are already right.

## Acceptance Criteria

- **AC-1** — Given a running kb-server, when an MCP client calls `tools/list`, then the `required`
  list of `searchKnowledgeBase` is exactly `query`, and that of `readKnowledgeBase` is exactly
  `path`.
- **AC-2** — Given the same `tools/list` answer, when the other tools are inspected, then
  `getRelatedKnowledge` requires exactly one parameter (the document), and
  `getKnowledgeBaseOverview` and `ping` require none.
- **AC-3** — Given the sample repository, when an MCP client calls `searchKnowledgeBase` with only
  `query`, then the call is not an error and returns the same hits as a call with `topK` 5 and no
  filters.
- **AC-4** — Given the sample repository, when an MCP client calls `readKnowledgeBase` with only
  `path`, then the call is not an error and returns the whole document; with `path` and `anchor`
  only, it returns that section.
- **AC-5** — Given a client that still sends placeholders, when it calls `readKnowledgeBase` with an
  empty `anchor`, `offset` 0 and `limit` 200000, or `searchKnowledgeBase` with `topK` 0 and empty
  filters, then the result equals that of the call without them.
- **AC-6** — Given the `tools/list` answer, when the properties of the two tools are inspected, then
  all parameters that existed before are still there with the same names and types, and each of the
  eight parameters has a non-empty description.
- **AC-7** — Given a call that leaves out a parameter that really is required (`query` or `path`),
  when it is made, then the client gets an error it can read, and the server keeps answering later
  calls.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server; one comment in `tools/agent-evals`, which is not a configured module |
| Contracts (MCP tools) | the schemas of two tools, additive: eight parameters go from required to optional (P-03) |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (MCP clients, kb-explorer) | MCP clients may omit the parameters, and see it once they list the tools again. The chat in kb-explorer uses the same tools and benefits too. REST is unchanged. |
| Knowledge base | `kb-server/README.md` (tool table) |

## Open Questions

- [resolved] Should this ticket also measure agent behaviour before and after, as KS-0011 suggests?
  → assumption: no. The schema is wrong whatever the numbers say, and the run needs an API key. It
  stays a follow-up.
