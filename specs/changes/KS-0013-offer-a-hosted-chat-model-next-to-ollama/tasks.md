# Tasks — KS-0013: Offer a hosted chat model next to Ollama

> **Stage 3 of 3 — the executable plan.** The implement stage works top to bottom and ticks each
> box only when its `verify:` check passes. Keep tasks small (one focused change, about one
> red→green cycle) and in dependency order:
>
> 1. Contracts (oms-contracts) and regeneration
> 2. Migration (new Liquibase changelog)
> 3. Behaviour, one task per AC or slice: write the failing test, implement, make it green
> 4. Wiring: API, messaging, configuration
> 5. Observability (logs, metrics)
> 6. Knowledge base and docs
> 7. Full verification (`spec verify`)
>
> Format, which the gate parses:
>
> ```
> - [x] **T-1** Imperative summary (AC-1, AC-2)
>   - files: path/one.java, path/two.yaml
>   - verify: `./gradlew test --tests 'org.example.oms…SomeTest'` passes
> ```
>
> Every AC must be covered by at least one task, and every task needs a `verify:` line. Tasks may
> be added during implementation; record why under Notes.

## Tasks

- [x] **T-1** Add `spring-ai-starter-model-anthropic` (BOM-managed) to `kb-server/build.gradle`; confirm the build and the existing suite still pass with both starters (P-06)
  - files: kb-server/build.gradle
  - verify: `cd kb-server && ./gradlew compileJava` passes
- [x] **T-2** Write failing `ChatProviderEnvironmentTest` (provider table, explicit `spring.ai.model.chat` kept), then implement `ChatProviderEnvironment` and register it in `META-INF/spring.factories` (AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatProviderEnvironmentTest.java, kb-server/src/main/java/io/kbserver/chat/ChatProviderEnvironment.java, kb-server/src/main/resources/META-INF/spring.factories
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatProviderEnvironmentTest'` passes
- [x] **T-3** Add `provider` to `ChatProperties`/`ChatStatus` and the status rules (unknown provider, missing key) in `KnowledgeChatService.status()`, with `ChatApiControllerTest` cases; add the `knowledge.chat.provider`, `spring.ai.anthropic.*` and Ollama `num-ctx`/`think-option` defaults to `application.yml` (AC-1, AC-3, AC-4, AC-5)
  - files: kb-server/src/main/java/io/kbserver/chat/ChatProperties.java, kb-server/src/main/java/io/kbserver/chat/ChatStatus.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java, kb-server/src/main/java/io/kbserver/chat/ChatConfig.java, kb-server/src/main/resources/application.yml, kb-server/src/test/java/io/kbserver/chat/ChatApiControllerTest.java, kb-server/src/test/java/io/kbserver/chat/ChatTestSupport.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatApiControllerTest'` passes
- [x] **T-4** Write failing `KnowledgeChatServiceTest#readableRedactsTheKey`, then redact the configured key in `readable` (AC-6)
  - files: kb-server/src/test/java/io/kbserver/chat/KnowledgeChatServiceTest.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.KnowledgeChatServiceTest'` passes
- [x] **T-5** Write `ChatProviderOllamaTest` with a JDK `HttpServer` Ollama stub: default provider is Ollama and available (AC-1); the `/api/chat` body carries `num_ctx` 8192, and configured values instead (AC-5; the thinking default is revised in T-12)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatProviderOllamaTest.java, kb-server/src/test/java/io/kbserver/chat/ChatProviderOllamaConfiguredTest.java, kb-server/src/test/java/io/kbserver/chat/OllamaStub.java, kb-server/src/test/java/io/kbserver/chat/StubHttpServer.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatProviderOllamaTest'` passes
- [x] **T-6** Write `ChatProviderAnthropicTest` with an Anthropic Messages streaming stub: tool call then text through `POST /api/kb/chat` (AC-2); a 401 echoing the key leaks it nowhere, with captured output (AC-6)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatProviderAnthropicTest.java, kb-server/src/test/java/io/kbserver/chat/ChatProviderAnthropicKeyTest.java, kb-server/src/test/java/io/kbserver/chat/AnthropicStub.java, kb-server/src/main/java/io/kbserver/chat/ApiKeyLogGuard.java, kb-server/src/test/java/io/kbserver/chat/ApiKeyLogGuardTest.java, kb-server/src/main/java/io/kbserver/chat/ChatConfig.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatProviderAnthropic*' --tests 'io.kbserver.chat.ApiKeyLogGuardTest'` passes
- [x] **T-7** Write `ChatProviderMissingKeyTest` and `ChatProviderUnknownTest` (context starts, tools and REST work, status reasons, 503) (AC-3, AC-4)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatProviderMissingKeyTest.java, kb-server/src/test/java/io/kbserver/chat/ChatProviderUnknownTest.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatProviderMissingKeyTest' --tests 'io.kbserver.chat.ChatProviderUnknownTest'` passes
- [x] **T-8** Run the whole kb-server suite (AC-1)
  - verify: `cd kb-server && ./gradlew check` passes
- [x] **T-9** Write the failing "names the model and provider" case in `ChatPanel.test.tsx`, then add `provider` to the `ChatStatus` type and the model line to `ChatPanel` (AC-7)
  - files: kb-explorer/src/types/index.ts, kb-explorer/src/components/ChatPanel.tsx, kb-explorer/src/components/ChatPanel.test.tsx
  - verify: `cd kb-explorer && npm test && npx tsc -b && npx eslint src` pass
- [x] **T-10** Docs and configuration: compose (`CHAT_PROVIDER`, `ANTHROPIC_API_KEY`), `.env.example`, kb-server README (Chat, Configuration, REST status row), root README, kb-explorer README (P-08)
  - files: docker-compose.yml, .env.example, README.md, kb-server/README.md, kb-explorer/README.md
  - verify: `node tools/docs-check/docs-check.mjs` passes
- [x] **T-11** Run spec verify
  - verify: `node specs/tools/spec.mjs verify KS-0013` exits 0
- [x] **T-12** Revised AC-5: change `ChatProviderOllamaTest` to expect no `think` field by default (red), then drop the `think-option: false` default from `application.yml` (AC-5)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatProviderOllamaTest.java, kb-server/src/main/resources/application.yml
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatProviderOllama*'` passes
- [x] **T-13** Docs for the thinking setting: kb-server README (Ollama settings with the measured `qwen3:4b` behaviour, the configuration block) (P-08)
  - files: kb-server/README.md
  - verify: `node tools/docs-check/docs-check.mjs` passes
- [x] **T-14** Run spec verify again after the revision
  - verify: `node specs/tools/spec.mjs verify KS-0013` exits 0


## Notes

- Verification also re-runs the `qwen3:4b` benchmark with the new Ollama defaults (latency, `ollama ps` context and VRAM) and, if a key is present in `.env`, one live Anthropic question.
