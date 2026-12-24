# Design — KS-0014: Mark optional tool parameters as optional

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- The tools are `@Tool` methods, registered by
  `kb-server/src/main/java/io/kbserver/kb/McpToolsConfig.java`. Spring AI 2.0 generates each input
  schema from the method signature (`JsonSchemaGenerator`). A parameter is **required unless it is
  annotated** `@ToolParam(required = false)`.
- In `kb-server/src/main/java/io/kbserver/kb/KnowledgeBaseTools.java`, `searchKnowledgeBase` leaves
  `topK`, `category`, `status`, `type` and `tag` without the annotation, and `readKnowledgeBase`
  leaves `anchor`, `offset` and `limit` without it.
- The MCP SDK validates arguments against that schema before it calls the method
  (`ToolInputValidator`, on by default). A call without these parameters is therefore refused today
  with `isError=true`, for example "required property 'topK' not found". The method, which handles
  absent values, is never reached.
- The method bodies need no change: `topK` absent or ≤ 0 means 5, blank filters are ignored, a
  blank `anchor` means the whole document, an absent `offset` means 0 and an absent `limit` means
  the rest of the document.
- kb-explorer's chat (`chat/ChatConfig.java`) builds its tools from the same methods, so it gets the
  corrected schemas without further work.
- Closest existing example: the `repository`, `relatedTo` and `relatedDepth` parameters of the same
  method, and `RelatedKnowledgeTool.getRelatedKnowledge`.

**Checked with a prototype** in a scratch copy, over a real MCP client and the sample repository:
before the change, `{query}` and `{path}` alone are refused. With the annotations added, both
succeed, and the answers with parameters left out, with `topK` 5, and with placeholders are
identical. A missing `query` or `path` gives a readable tool error, before and after.

## Approach

1. **`KnowledgeBaseTools.java`**: annotate the eight parameters with
   `@ToolParam(required = false, description = …)`. Signatures, method bodies, tool descriptions
   and the shorter Java overloads stay as they are.
2. **New test `kb-server/src/test/java/io/kbserver/McpToolContractTest.java`**: starts the server on
   a random port, and talks to `/mcp` with the MCP SDK's own client
   (`McpClient.sync(HttpClientStreamableHttpTransport…)`), so schema generation, validation and the
   call are all covered. Its setup follows `KbServerApplicationTests`: profiles `test` and `dev`,
   the sample repository, embeddings off.
3. **Documentation**: `kb-server/README.md`, and the outdated comment in
   `tools/agent-evals/agent_evals/kb.py`.

## Contract Changes

Compatible (P-03): `required` shrinks and descriptions are added. Names, types and
`additionalProperties: false` stay.

| Tool | `required` before | `required` after |
|---|---|---|
| `searchKnowledgeBase` | `query, topK, category, status, type, tag` | `query` |
| `readKnowledgeBase` | `path, anchor, offset, limit` | `path` |
| `getRelatedKnowledge` | `entity` | unchanged |
| `getKnowledgeBaseOverview`, `ping` | none | unchanged |

Descriptions of the eight parameters:

| Parameter | Description |
|---|---|
| `topK` | Number of results, 1 to 20 (default 5) |
| `category` | Limit results to one category (top-level folder of a repository) |
| `status` | Limit results to one status: 'draft', 'stable' or 'deprecated' (default: all but deprecated) |
| `type` | Limit results to documents of one type (front matter 'type') |
| `tag` | Limit results to documents with this tag |
| `anchor` | Read only this section: the anchor from a citation, or the section title (default: the whole document) |
| `offset` | First character of the body to return, for long documents (default 0) |
| `limit` | Maximum number of characters of the body to return (default: up to the end) |

There is no change to REST or the `kb://` resources.

## Data & Persistence

None — nothing is stored, and the index does not change.

## Events & Messaging

None — kb-server sends no messages.

## Domain, State & Orchestration

No new validation. A missing `query` or `path` is still refused by the MCP SDK's schema validation:
a tool result with `isError=true` that names the missing property. AC-7 tests this so that it stays
so.

## Alternatives & Decisions

- **Decision: annotate each parameter with `@ToolParam(required = false)`.** This is the pattern the
  other optional parameters already follow, and it carries the description too. Rejected:
  - JSpecify `@Nullable` on the parameters: a second convention next to the existing one, and
    `@ToolParam` is still needed for the description.
  - Switching off input validation (`validateToolInputs`): the schema would still tell agents to
    send the parameters, and invalid calls would no longer be caught.
- **Decision: test through a real MCP client over HTTP.** Rejected: checking only
  `ToolDefinition.inputSchema()` in process, which skips the SDK's validation, the part that refuses
  the calls today. `StdioTransportTest` stays about the transport.
- **Decision: the expected `required` lists are written out for all five tools, together with the
  set of tool names.** A new tool, or a new parameter without the annotation, then fails the test
  until somebody decides on it.
- **No new dependency.** The MCP client is in `mcp-core`, which the MCP server starter already
  brings in. The prototype compiled against it without a build change.

## Risks & Mitigations

- **Clients cache the tool list** and keep the old schema until they reconnect. Their calls with all
  parameters keep working (AC-5). The README's reconnect note is extended to changed tools.
- **Agents may now omit `limit` and read very long documents in full.** This is the documented
  behaviour of the tool, and the description of `limit` names its default. Changing the default is
  out of scope.
- **The descriptions could drift from the code** (default 5, maximum 20). They state the values of
  `DEFAULT_TOP_K` and `MAX_TOP_K`; the README states the same.
- **Test time:** one more Spring context, without embeddings.

## Test Strategy

All tests are new, in `kb-server/src/test/java/io/kbserver/McpToolContractTest.java`, level
integration (server on a random port, MCP client over HTTP).

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | integration | McpToolContractTest#onlyTheQueryAndThePathAreRequired | `tools/list`: `required` is exactly `[query]` and `[path]` |
| AC-2 | integration | McpToolContractTest#requiredParametersOfTheOtherTools | the set of tools is the known five; `getRelatedKnowledge` requires exactly `entity`; `getKnowledgeBaseOverview` and `ping` require nothing |
| AC-3 | integration | McpToolContractTest#searchWithOnlyAQueryUsesTheDefaults | no error, has hits, and equals the call with `topK` 5 |
| AC-4 | integration | McpToolContractTest#readWithOnlyAPathReturnsTheDocument, #readWithPathAndAnchorReturnsTheSection | the whole document with its outline; only the section, with its line range |
| AC-5 | integration | McpToolContractTest#placeholdersGiveTheSameAnswerAsLeavingThemOut | equal text for both tools, with and without placeholders |
| AC-6 | integration | McpToolContractTest#parametersKeepTheirNamesAndTypesAndAreDescribed | exact name → type map of both tools; the eight descriptions are not blank |
| AC-7 | integration | McpToolContractTest#missingRequiredParameterIsAReadableErrorAndTheServerGoesOn | `isError` with a text naming `query` or `path`; the next `ping` answers `pong` |

Before the change, AC-1, AC-3, AC-4, AC-5 and AC-6 must fail. AC-2 and AC-7 describe behaviour that
already holds, and pass from the start as regression tests.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | the descriptions name no repository or domain; the test uses `examples/sample-knowledge` |
| P-02 | Knowledge repositories are read-only and confined | n/a | no new entry point that takes a path; `path` is resolved as before |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | required → optional only; names and types are fixed by the AC-6 test, old calls by the AC-5 test |
| P-04 | Retrieval changes are measured | n/a | no change to indexing, ranking or search defaults; `RetrievalEvalTest` still runs in `./gradlew check` |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | `McpToolContractTest` is written first and covers every AC |
| P-06 | Simplicity and dependencies | comply | eight annotations, no new dependency |
| P-07 | Observability and errors | comply | a missing parameter stays a tool error with a clear message (AC-7); logging unchanged |
| P-08 | Documentation follows behaviour | comply | kb-server README updated in this ticket; follow-up note for consumers: reconnect MCP clients |

## Knowledge Base Updates

- `kb-server/README.md` → "MCP tools": say that parameters marked `?` are optional in the tool
  schema and can simply be left out, and extend the reconnect note to changed tools. The table
  already marks the right parameters.
- `tools/agent-evals/agent_evals/kb.py`: the comment in `KbClient.read` no longer says that every
  parameter is required; it says that the four are sent so the harness also works against servers
  from before this change. The call itself stays.
