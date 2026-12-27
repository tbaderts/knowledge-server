# Proposal — KS-0009: Remove the unused MCP transport setting

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

The ticket Goal (a KS-0005 follow-up) says that `mcp.transport` in `application.yml` and the
`MCP_TRANSPORT` switch in `run-server.sh` and `run-server.ps1` are read by no code, because "the
transport follows the Spring profile". It asks to remove them, or to wire them up, and to keep the
docs in step.

Checking that premise showed a bigger problem: **the default profile does not serve MCP over
stdio at all.**
- I started the built jar with no profile, as `run-server.sh` does, and sent an MCP `initialize`
  request on stdin. Nothing came back.
- Spring AI 2.0's stdio transport is switched by `spring.ai.mcp.server.stdio`, which defaults to
  `false` (from the `spring-ai-autoconfigure-mcp-server-common` metadata). Nothing in the repository
  sets it.
- The same jar started with `--spring.ai.mcp.server.stdio=true` answered `initialize` with the
  server's capabilities.

So the profile does select the web server (`none` by default, `reactive` in `local` and `dev`), but
not the stdio transport. Everything documented as "MCP over stdio" therefore does not work:
- the kb-server README's default profile;
- `run-server.sh` and `run-server.ps1`;
- the MCP client configuration that points at `run-server.sh`.

A client that starts kb-server as a subprocess gets no answer. Meanwhile the setting that looks
like it chooses the transport, `mcp.transport` / `MCP_TRANSPORT`, does nothing. Doing nothing leaves
stdio clients broken, with a decoy switch that suggests otherwise.

## What Changes

- **The default profile serves MCP over stdio.** kb-server started with no profile answers MCP
  requests on stdin and stdout. This is what the README and the run scripts already promise. Today
  it does not.
- **`local` and `dev` keep serving MCP over streamable HTTP**, and do not read stdin.
- **`mcp.transport` is removed** from `application.yml`, and **the `MCP_TRANSPORT` switch is removed**
  from `run-server.sh` and `run-server.ps1`. The profile is the one way to choose the transport. The
  scripts' comments say so.
- Tests prove both transports per profile, and that the removed setting stays gone.
- The kb-server README's Profiles table and Run section say how the transport is chosen. Nothing
  mentions `MCP_TRANSPORT`.
- **BREAKING?** No. `MCP_TRANSPORT=http` never had an effect, so nobody can depend on it. Anyone
  who passed `--mcp.transport=…` by hand now gets an unused property, which Spring ignores.

## Scope

### In scope

- `kb-server/src/main/resources/application*.yml`, `kb-server/run-server.sh`,
  `kb-server/run-server.ps1`.
- Tests: an end-to-end stdio test (a subprocess speaking JSON-RPC), and a per-profile
  configuration test.
- `kb-server/README.md`, and the root README if it describes the transport switch.

### Out of scope

- Wiring a transport switch that is independent of the profile, such as stdio together with HTTP in
  one process. Rejected: the profiles already separate the two uses, and the goal accepts removal.
- Changing the HTTP side (`/mcp`, the streamable protocol, the port, Docker Compose).
- MCP tool behaviour.

## Acceptance Criteria

- **AC-1** — Given kb-server started with no profile (the default, as the run scripts start it),
  when an MCP client writes `initialize` and then `tools/list` as JSON-RPC lines to its stdin, then:
  - it answers `initialize` on stdout with a JSON-RPC result that has `capabilities.tools`;
  - it answers `tools/list` with exactly the five tools `searchKnowledgeBase`,
    `readKnowledgeBase`, `getKnowledgeBaseOverview`, `getRelatedKnowledge` and `ping`;
  - every line on stdout is a JSON-RPC message (no log line or banner).

  A kb-server test proves this by starting the server as a separate process.
- **AC-2** — Given the configuration of each profile, when it is resolved, then:
  - default: no web server, stdio transport on;
  - `local` and `dev`: reactive web server on port 8091, stdio transport off.

  A kb-server test proves this from the real configuration files.
- **AC-3** — Given the repository, when `kb-server/src/main/resources/`, `kb-server/run-server.sh`,
  `kb-server/run-server.ps1`, `README.md`, `kb-server/README.md` and `.env.example` are searched,
  then none contains `mcp.transport` or `MCP_TRANSPORT`. A kb-server test proves this.
- **AC-4** — Given the documentation, when it is read, then:
  - the kb-server README's Profiles table and Run section say that the profile chooses the
    transport (default: stdio; `local`/`dev`: streamable HTTP at `/mcp`);
  - the run scripts' header comments say the same.

  `node tools/docs-check/docs-check.mjs` reports 0 errors.
- **AC-5** — Given the change, when `./gradlew check` runs, then it passes, with no test removed or
  weakened. The existing HTTP tests (`KbServerApplicationTests`, `KnowledgeApiControllerTest`) keep
  passing unchanged.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server (configuration, run scripts, tests, README) |
| Contracts (OpenAPI / Avro) | none. The MCP tools are unchanged, and stdio now actually serves them. |
| Data (tables, migrations) | none |
| Events / Kafka topics | none |
| Consumers (oms-ui, downstream) | MCP clients that start kb-server over stdio start working. HTTP clients and kb-explorer are unchanged. |
| Knowledge base | `kb-server/README.md` (Profiles, Run); possibly the root README's MCP client section |

## Open Questions

- [resolved] Remove the switch or wire it? → assumption: remove it, and make the profile the one
  switch. The profile already chooses the web server, and two switches that must agree would let
  them disagree. Reversible.
- [resolved] Is fixing the stdio transport within this ticket's goal? → Yes: the goal is that the
  transport setting is truthful, and "the transport follows the profile" is only true once the
  default profile enables stdio. This proposal makes that explicit for approval.
- [resolved] How is AC-1 tested without a packaged jar? → assumption: the test starts
  `io.kbserver.KbServerApplication` in a child JVM with the test classpath, embeddings off and the
  sample repository, and talks JSON-RPC over its stdin and stdout.
