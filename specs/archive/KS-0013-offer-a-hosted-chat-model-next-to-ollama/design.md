# Design — KS-0013: Offer a hosted chat model next to Ollama

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- KS-0012 added chat (`kb-server/src/main/java/io/kbserver/chat`):
  - `KnowledgeChatService` drives the tool loop over a provider-neutral `ChatModel`, which it gets
    from `ObjectProvider<ChatModel>` (`getIfAvailable()`).
  - The step options start from the model's own options (`chatModel.getOptions()`, `mutate()`),
    adding the tools and `knowledge.chat.model` when that is set.
  - `ChatProperties` is `knowledge.chat.*`; `ChatConfig` builds the service; `ChatApiController`
    serves `/api/kb/chat` and `/api/kb/chat/status`; `ChatStatus(available, model, reason)`.
  - Tests: `KnowledgeChatServiceTest` and `ChatApiControllerTest` with the fake `ScriptedChatModel`;
    `KbServerApplicationTests` (`@SpringBootTest`, profiles `test` + `dev`) for the wiring.
- Spring AI 2.0.0, inspected from the jars:
  - `spring-ai-autoconfigure-model-ollama` (already on the class path) and
    `spring-ai-autoconfigure-model-anthropic` both create their `ChatModel` under
    `@ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "<provider>",
    matchIfMissing = true)`. With both on the class path and the property unset, **two** `ChatModel`
    beans would exist and `getIfAvailable()` would fail.
  - The Anthropic auto-configuration builds the client from `spring.ai.anthropic.api-key` /
    `base-url` / `timeout` and the options from `spring.ai.anthropic.chat.options.*` (`model`,
    `max-tokens`). It uses the official `anthropic-java` SDK (OkHttp).
  - Ollama chat options are under `spring.ai.ollama.chat.options.*`; `num-ctx` (Integer) and
    `think-option` (enum `TRUE|FALSE|HIGH|MEDIUM|LOW`) exist.
- Measured in KS-0012/KS-0013: `qwen3:4b` runs with `context_length 4096` (`ollama ps`) when nothing
  sets `num_ctx`.
- Read: proposal.md, `specs/project.md`, the policies, kb-server README (Chat, Configuration),
  `TransportProfilesTest` (how the yml files are resolved in tests).

## Approach

**One chat model bean, chosen at startup.** A new `ChatProviderEnvironment`
(`EnvironmentPostProcessor`, registered in `META-INF/spring.factories`) reads
`knowledge.chat.provider` (default `ollama`) and sets `spring.ai.model.chat`, unless the deployment
set `spring.ai.model.chat` itself:

| `knowledge.chat.provider` | API key (`spring.ai.anthropic.api-key`) | `spring.ai.model.chat` | Chat model bean |
|---|---|---|---|
| `ollama` (default) | n/a | `ollama` | Ollama |
| `anthropic` | set | `anthropic` | Anthropic |
| `anthropic` | blank | `none` | none (chat unavailable, startup unaffected) |
| anything else | n/a | `none` | none (chat unavailable) |

So at most one `ChatModel` exists, a missing key can never break startup (the Anthropic client is
not built), and the embedding model (`spring.ai.model.embedding`, unchanged) stays on Ollama.

**Status.** `KnowledgeChatService.status()` gains the provider and reasons, in this order:
1. `enabled` false → as today;
2. provider not `ollama`/`anthropic` → "Unknown chat provider '<p>': use ollama or anthropic.";
3. provider `anthropic` and blank key → "No Anthropic API key: set ANTHROPIC_API_KEY.";
4. no `ChatModel` bean → "No chat model is configured." (as today);
5. otherwise available, with `model` = `knowledge.chat.model` or the provider's default model.

`ChatStatus` becomes `(available, provider, model, reason)`; the JSON gains `provider` (additive).

**Configuration** (`application.yml`):

```yaml
knowledge:
  chat:
    provider: ollama            # ollama | anthropic   (KNOWLEDGE_CHAT_PROVIDER)
spring:
  ai:
    anthropic:
      api-key: ${ANTHROPIC_API_KEY:}
      chat:
        options:
          model: claude-haiku-5-5
          max-tokens: 2048
    ollama:
      chat:
        options:
          num-ctx: 8192         # the default 4096 silently cuts long tool results
          # think-option: not set: the model's own default (revised proposal, AC-5)
```

`knowledge.chat.model` keeps its meaning (KS-0012): an override for the selected provider's model;
empty means the provider default (`claude-haiku-5-5` for Anthropic, the Ollama default model).
No provider-specific code in `KnowledgeChatService`: the Ollama settings live in the Ollama options
the service already starts from.

**Key secrecy.** The key is only read through the property placeholder above. `ChatProperties`,
`ChatStatus` and logs never hold it. `KnowledgeChatService.readable(e)` additionally replaces any
occurrence of the configured key in an error message with `[redacted]` before it becomes an `error`
event (defence in depth; provider SDK messages should not contain it).

**kb-explorer.** `ChatStatus` type gains `provider`; `ChatPanel` shows a muted line under the
header, "`<model>` · `<Provider label>`" (`ollama` → "Ollama", `anthropic` → "Anthropic"), when
`available`.

**Docs/config:** `docker-compose.yml` passes `KNOWLEDGE_CHAT_PROVIDER: ${CHAT_PROVIDER:-ollama}` and
`ANTHROPIC_API_KEY: ${ANTHROPIC_API_KEY:-}`; `.env.example` lists both (key commented, empty); the
compose/README example model for Ollama becomes `qwen3:4b`; kb-server README (Chat: providers, what
is sent to Anthropic, the Ollama settings; Configuration); root README Chat paragraph.

**What-Changes mapping:** provider selection → `ChatProviderEnvironment`, `application.yml`;
key → yml placeholder, redaction in `readable`; Ollama settings → `application.yml`; status
`provider` → `ChatStatus`, `KnowledgeChatService.status`; panel line → `ChatPanel`, types; docs →
READMEs, compose, `.env.example`.

**Changed during implementation (T-6).** The leak test (AC-6) showed that Spring AI itself
(`AnthropicChatModel` "Error processing streaming response", `MessageAggregator` "Aggregation
Error") logs a failed answer with the provider's whole response body at ERROR. Redacting our own
messages is not enough, and silencing those loggers one by one would not hold. So `ApiKeyLogGuard`
(a Logback `TurboFilter` bean, active only when a key is set) drops any log event whose message,
string argument or exception chain contains the key. Our own redacted WARN line still records the
failure. Logback is Spring Boot's default logging back end, already on the class path, so there is
no new dependency, and logging calls still go through SLF4J (P-07). Tested by `ApiKeyLogGuardTest`
and `ChatProviderAnthropicKeyTest`.

**Changed during implementation (T-3).** `ChatProperties` got a second, shorter constructor (the
default provider) for the existing tests. The canonical one is marked `@ConstructorBinding`, so
configuration binding still uses it.

## Contract Changes

Additive field in `GET /api/kb/chat/status`:

```yaml
GET /api/kb/chat/status:
  200 application/json:
    { available: boolean, provider: "ollama" | "anthropic" | string, model: string | null, reason: string | null }
```

New configuration: `knowledge.chat.provider` (default `ollama`); defaults for
`spring.ai.anthropic.*` and `spring.ai.ollama.chat.options.num-ctx` as above; `think-option` stays
configurable and unset.
Environment: `KNOWLEDGE_CHAT_PROVIDER`, `ANTHROPIC_API_KEY` (compose: `CHAT_PROVIDER`). No MCP tool,
resource or other REST change.

## Data & Persistence

None — no stored state; the key lives only in the process environment.

## Events & Messaging

None — the SSE stream of KS-0012 is unchanged.

## Domain, State & Orchestration

None beyond the status rules above (order of the unavailable reasons) and the provider table. The
chat request/stream behaviour (validation, 400/503, step loop) is unchanged; a missing key or an
unknown provider yields `503` through the existing `status().available()` check.

## Alternatives & Decisions

- **Decision: Spring AI Anthropic starter (`spring-ai-starter-model-anthropic`, BOM 2.0.0) — new
  Gradle dependency (P-06).** It brings `spring-ai-anthropic`, the official `anthropic-java` SDK and
  OkHttp. Rejected: a hand-written client for the Messages API (streaming, tool-use blocks and
  error handling to write and maintain ourselves); an OpenAI-compatible gateway (another service to
  run). The starter plugs into the existing provider-neutral `ChatModel` loop with no chat code
  change.
- **Decision: select the provider by setting `spring.ai.model.chat` in an `EnvironmentPostProcessor`**
  — rejected: a yml placeholder `spring.ai.model.chat: ${knowledge.chat.provider}` (cannot turn
  chat off when the key is missing, so a blank key could fail startup or create a broken client);
  excluding auto-configurations and building both models in our own `@Configuration` (duplicates
  Spring AI's wiring of options, retries and observation).
- **Decision: Ollama settings as `spring.ai.ollama.chat.options` defaults in `application.yml`** —
  rejected: new `knowledge.chat.ollama.*` properties copied into the options in code
  (provider-specific code in the service for no gain; the Spring AI keys are documented).
- **Decision: default Claude model `claude-haiku-5-5`, `max-tokens: 2048`** (approved assumption);
  configurable.
- **Decision: a missing key or unknown provider makes chat unavailable, never fails startup** —
  kb-server's main job is MCP and search; chat is optional.

## Risks & Mitigations

- **The Anthropic SDK's streaming tool-call mapping in Spring AI 2.0 differs from Ollama's** (tool
  input arriving as `input_json_delta` chunks): the service collects tool calls from all chunks
  already; `ChatProviderAnthropicTest` drives a real `AnthropicChatModel` against a stub server
  speaking the Messages streaming format, including a tool call.
- **Larger Ollama context costs VRAM**: measured in verification (`ollama ps`, `nvidia-smi`) with
  `qwen3:4b`; configurable down.
- **Thinking (revised after the benchmark, approved 2026-12-15).** Ollama's `qwen3:4b`
  (Qwen3-4B-2507) always thinks, and with `think=false` it writes the reasoning into the answer.
  So no default is set: no `think` field is sent and the model decides. The README documents
  `think-option: false` for hybrid models and a non-thinking model (`qwen3:4b-instruct`) or
  Anthropic for faster answers.
- **Key leaks**: never logged by our code; redaction of error messages; AC-6 test captures output.
- **Spring Boot 4 `EnvironmentPostProcessor` package/registration differs from Boot 3**: verified at
  implementation by the context tests (AC-1, AC-3, AC-4 fail if it is not applied).

## Test Strategy

Stub servers use the JDK's `com.sun.net.httpserver.HttpServer` (no new test dependency).

| AC | Level (unit / web-mvc / integration / e2e) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | integration | `io.kbserver.chat.ChatProviderOllamaTest#ollamaIsTheDefaultProvider` | `@SpringBootTest` (test+dev, chat enabled, Ollama base-url = stub): exactly one `ChatModel`, an `OllamaChatModel`; status `available`, `provider` `ollama`, the configured model |
| AC-2 | integration | `io.kbserver.chat.ChatProviderAnthropicTest#anthropicAnswersThroughTheToolLoop` | provider `anthropic`, key `test-key`, base-url = stub: POST via `WebTestClient.bindToApplicationContext` → stub saw `x-api-key: test-key`, model `claude-haiku-5-5` (default) and the four tools; stub returns a `readKnowledgeBase` tool call then text; stream ends with `done` listing that `sample/…` document; status `provider` `anthropic` |
| AC-3 | integration | `io.kbserver.chat.ChatProviderMissingKeyTest#startsWithoutKeyAndReportsIt` | provider `anthropic`, no key: context starts, no `ChatModel` bean, `KnowledgeBaseTools.searchKnowledgeBase` answers, `/api/kb/repositories` 200, status reason names `ANTHROPIC_API_KEY`, POST 503 Problem+JSON |
| AC-4 | integration + unit | `io.kbserver.chat.ChatProviderUnknownTest#unknownProviderIsUnavailable`; `io.kbserver.chat.ChatProviderEnvironmentTest` (table above, and an explicit `spring.ai.model.chat` left alone) | context starts, status reason names `ollama` and `anthropic` |
| AC-5 | integration | `ChatProviderOllamaTest#sendsContextSizeAndLeavesThinkingToTheModel`, `ChatProviderOllamaConfiguredTest#sendsConfiguredValues` | the stub's captured `/api/chat` body has `options.num_ctx` 8192 and no `think` field; with `num-ctx: 4096` / `think-option: true` set, those are sent |
| AC-6 | integration + unit | `io.kbserver.chat.ChatProviderAnthropicKeyTest#keyNeverLeaks` (stub answers 401 echoing the key in its error body; `OutputCaptureExtension`); `KnowledgeChatServiceTest#readableRedactsTheKey`; `ApiKeyLogGuardTest` | the key is absent from the status JSON, the `error` event, and captured log output |
| AC-7 | vitest | `kb-explorer/src/components/ChatPanel.test.tsx` → "names the model and provider" | status `{available, provider: 'ollama', model: 'qwen3:4b'}` → "qwen3:4b · Ollama"; `anthropic` → "Anthropic" |

Existing suites stay green: KS-0012 chat tests, `KbServerApplicationTests` (default provider
Ollama, chat off), `TransportProfilesTest`, `RepositoryNeutralityTest`, `App.test.tsx`.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | No repository named; tests use the bundled sample / temp repositories |
| P-02 | Knowledge repositories are read-only and confined | comply | Same read-only tools for both providers; nothing written. Sending excerpts to Anthropic is opt-in and documented (approved in the proposal) |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | Only an additive `provider` field in the chat status; KS-0012 settings keep their meaning |
| P-04 | Retrieval changes are measured | n/a | Indexing, chunking, ranking and search untouched (embeddings stay on Ollama) |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Each AC mapped above; stub-server tests written before the wiring |
| P-06 | Simplicity and dependencies | comply | One new dependency, `spring-ai-starter-model-anthropic`, justified above; no new test dependency, no new service |
| P-07 | Observability and errors | comply | SLF4J only; unavailable reasons in the status and 503 Problem+JSON; provider errors as `error` events with the key redacted |
| P-08 | Documentation follows behaviour | comply | kb-server README, root README, `.env.example`, compose updated; consumer note in verification follow-ups |

## Knowledge Base Updates

- `kb-server/README.md`: Chat (providers, `knowledge.chat.provider`, what goes to Anthropic, the
  Ollama context default and its VRAM cost, the thinking setting and the measured `qwen3:4b`
  behaviour, `qwen3:4b` as the suggested local model),
  Configuration block, REST API status row (`provider`).
- `README.md` (root): Chat paragraph with both providers and the data note.
- `.env.example`, `docker-compose.yml`: `CHAT_PROVIDER`, `ANTHROPIC_API_KEY`.
- `kb-explorer/README.md`: the panel shows the model and provider.
