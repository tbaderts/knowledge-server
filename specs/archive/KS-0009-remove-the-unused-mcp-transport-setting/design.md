# Design — KS-0009: Remove the unused MCP transport setting

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- `kb-server/src/main/resources/application.yml`:
  - `spring.main.web-application-type: none`;
  - `spring.ai.mcp.server.protocol: STREAMABLE`;
  - a top-level `mcp.transport: stdio` that no code reads (`grep` finds no `mcp.transport` in
    `src/main/java`).
- `application-local.yml` and `application-dev.yml` set `web-application-type: reactive`. Docker
  Compose runs `dev`.
- Spring AI 2.0 (`spring-ai-autoconfigure-mcp-server-common`) switches the stdio transport with
  `spring.ai.mcp.server.stdio`, default `false`. Nothing sets it.
- Probe (2026-12-11), built jar started with no profile, `initialize` written to stdin:
  - without the property, no answer;
  - with `--spring.ai.mcp.server.stdio=true`, a JSON-RPC result with the capabilities
    (`tools`, `resources`, `prompts`, `logging`, `completions`).
- `run-server.sh` and `run-server.ps1` build the jar and pass `--mcp.transport=${MCP_TRANSPORT:-stdio}`.
- `logback-spring.xml`: profiles `mcp,default` log to the file and OTLP only, so stdout stays clean.
  `local,dev` also log to the console.
- In-process tests all activate `test`. Some do not activate `dev`: `McpLoggingConfigTest`,
  `OtlpExportIntegrationTest`, `TelemetryConfigurationTest`, `RelationKeysContextTest`,
  `RelationKeysUnsetContextTest`. Once the default enables stdio, they would start a stdio transport
  on the Gradle worker's stdin and stdout.
- **Closest examples:**
  - `McpLoggingConfigTest`, for profile-specific behaviour;
  - `RepositoryNeutralityTest`, for scanning repository files from `..`.

## Approach

### 1. Configuration

- `application.yml`:
  - add `spring.ai.mcp.server.stdio: true` next to `protocol`, with the comment "Default profile: MCP
    over stdio (stdin/stdout); local and dev switch it off and serve /mcp over HTTP";
  - remove the `mcp:` / `transport: stdio` block.
- `application-local.yml` and `application-dev.yml`: add `spring.ai.mcp.server.stdio: false`.
- `src/test/resources/application-test.yml`: add `spring.ai.mcp.server.stdio: false`, with the
  comment "in-process tests never own the JVM's stdin/stdout; StdioTransportTest covers stdio in a
  child process".

### 2. Run scripts

- `run-server.sh` and `run-server.ps1` drop `MCP_TRANSPORT` and `--mcp.transport`.
- Their header comments say: "Without SPRING_PROFILES_ACTIVE the server speaks MCP over stdio
  (what an MCP client starts as a subprocess). With SPRING_PROFILES_ACTIVE=local or dev it serves
  MCP over HTTP at /mcp instead."

### 3. `io.kbserver.StdioTransportTest` (AC-1)

1. Start a child JVM with `ProcessHandle.current().info().command()` and
   `-cp System.getProperty("java.class.path")`, running `io.kbserver.KbServerApplication` with
   `--knowledge.index.embeddings.enabled=false` and no profile. The working directory is
   `kb-server`, so the default repository `../examples/sample-knowledge` resolves. The child's
   stderr goes to a temp file, for the failure message.
2. Write `initialize` (id 1), the `notifications/initialized` notification, and `tools/list` (id 2)
   to stdin, one JSON line each.
3. Read stdout lines on a reader thread until the answer with id 2 arrives, with a 60 s timeout.
   Parse every line with Jackson (already on the classpath).
4. Assert:
   - every line is a JSON object with `"jsonrpc":"2.0"`;
   - answer 1 has `result.capabilities.tools`;
   - answer 2's `result.tools[*].name` equals the set of the five tools.
5. In `finally`: close stdin and destroy the process forcibly.

### 4. `io.kbserver.TransportProfilesTest` (AC-2, AC-3)

- `profilesChooseTheTransport` (AC-2): for the default profile, `local` and `dev`, build a
  `StandardEnvironment` and apply
  `ConfigDataEnvironmentPostProcessor.applyTo(env, new DefaultResourceLoader(), new
  DefaultBootstrapContext(), profiles)`. This is the same config-data loading Spring Boot runs at
  startup, so the real `application*.yml` files are read. Assert:
  - `spring.main.web-application-type`: `none` / `reactive` / `reactive`;
  - `spring.ai.mcp.server.stdio`: `true` / `false` / `false`;
  - `server.port`: `8091`.
- `removedTransportSwitchStaysGone` (AC-3): read `src/main/resources/*`, `run-server.sh`,
  `run-server.ps1`, `README.md`, `../README.md` and `../.env.example`, and assert that none contains
  `mcp.transport` or `MCP_TRANSPORT`.

### 5. Documentation (AC-4)

- `kb-server/README.md` Profiles table: a Transport column (default: "MCP over stdio";
  `local`/`dev`: "MCP over streamable HTTP at `/mcp`"), and one sentence: "The profile is the only
  switch: there is no separate transport setting."
- `kb-server/README.md` Run: the stdio run says it uses the default profile, and the HTTP run uses
  `local`.

| What Changes (proposal) | Where |
|---|---|
| Default profile serves stdio | `application.yml` (`spring.ai.mcp.server.stdio: true`) |
| `local`/`dev` HTTP only | `application-local.yml`, `application-dev.yml` |
| `mcp.transport` / `MCP_TRANSPORT` removed | `application.yml`, `run-server.sh`, `run-server.ps1` |
| Tests | `StdioTransportTest`, `TransportProfilesTest`; `application-test.yml` keeps in-process tests off stdio |
| Docs | `kb-server/README.md`, the run scripts' comments |

## Contract Changes

None. The MCP tools, resources and prompts are unchanged. Over stdio they are now actually served (AC-1 checks the tool list).

## Data & Persistence

None.

## Events & Messaging

None.

## Domain, State & Orchestration

None — transport configuration only.

## Alternatives & Decisions

- **Decision: the profile is the one switch; remove `mcp.transport` / `MCP_TRANSPORT`**
  (approved in the proposal). Rejected: wiring `MCP_TRANSPORT` to set
  `spring.ai.mcp.server.stdio` and the web application type. That would be two switches that must
  agree, and `MCP_TRANSPORT=http` without `local`/`dev` would still have no web server.
- **Decision: switch stdio off in `application-test.yml`**, not per test class. Every in-process
  test uses `test`, and none of them may read the JVM's stdin. Rejected: annotating five classes
  (easy to forget in the next one).
- **Decision: prove stdio in a child JVM from the test classpath.** It runs the real `main`, the
  real default profile and the real stdout. Rejected:
  - an in-process `StdioServerTransportProvider` with swapped streams: it does not prove the
    configuration or the stdout cleanliness;
  - a test that needs the packaged jar: `check` does not build `bootJar` before `test`.
- **No new dependency:** Jackson and Spring Boot's config-data API are on the classpath already.

## Risks & Mitigations

- **A log line or banner on stdout would corrupt the protocol.** Mitigation: AC-1 parses every
  stdout line as JSON-RPC. The default profile's logback has no console appender, and the banner is
  off in `application.yml`.
- **The child JVM picks up a developer's `kb-server/.env`** (optional config import) or environment
  variables such as `SPRING_PROFILES_ACTIVE=local`, which would switch stdio off. Mitigation (after
  the review): the child runs in a temporary directory, so no `.env` is found. The `SPRING_*`,
  `KNOWLEDGE_*`, `OTLP_*` and `MCP_*` variables are removed from its environment, the profile is
  passed explicitly empty, and the sample repository is passed by path.
- **Slow or hanging child.** Mitigation: a 60 s timeout, a forced destroy in `finally`, and the
  child's stderr in the failure message.
- **Some untested setting in a user's setup relies on stdio being off by default.** Mitigation:
  without stdio, the default profile had no working transport at all, so nothing usable depended
  on it.

## Test Strategy

| AC | Level | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | system (child JVM, real stdio) | `io.kbserver.StdioTransportTest#defaultProfileServesMcpOverStdio` | `initialize` answers with `capabilities.tools`; `tools/list` returns exactly the five tools; every stdout line is JSON-RPC |
| AC-2 | unit (real config files) | `io.kbserver.TransportProfilesTest#profilesChooseTheTransport` | default: web none, stdio true; `local`/`dev`: web reactive, stdio false; port 8091 |
| AC-3 | unit (repository files) | `io.kbserver.TransportProfilesTest#removedTransportSwitchStaysGone` | no `mcp.transport` / `MCP_TRANSPORT` in config, scripts, READMEs, `.env.example` |
| AC-4 | docs | `node tools/docs-check/docs-check.mjs`; README review in verification | Profiles table and Run section say the profile chooses the transport; 0 errors |
| AC-5 | suite | `./gradlew check` (JUnit XML) | passes; previous tests all still present (229 before) plus the new ones |

## Policy Compliance

<!-- For every policy in specs/policies/architecture-policies.md: Status is `comply`, `n/a` or
     `exception`. For comply, say *how* briefly. n/a and exception need a justification. Any
     exception forces human approval of this design. -->

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | No repository named: the child uses the default sample repository from `application.yml`. |
| P-02 | Knowledge repositories are read-only and confined | n/a | No path-taking entry point changed. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | No tool, resource or REST change. Stdio clients gain a transport that works; HTTP is unchanged (the existing HTTP tests pass unchanged). |
| P-04 | Retrieval changes are measured | n/a | No retrieval change. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | `StdioTransportTest` and `TransportProfilesTest` are written first. Today they fail: no stdio answer, stdio not true by default, `mcp.transport` present. |
| P-06 | Simplicity and dependencies | comply | No new dependency. Removes a dead setting, and adds one property per profile. |
| P-07 | Observability and errors | comply | stdout stays protocol-only (asserted); logs keep going to the file and OTLP in the default profile. |
| P-08 | Documentation follows behaviour | comply | kb-server README (Profiles, Run) and the run scripts' comments updated; docs-check 0 errors. |

## Knowledge Base Updates

- `kb-server/README.md`: Profiles table (Transport column) and the Run section.
