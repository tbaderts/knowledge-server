# Tasks — KS-0012: Add a chat feature to kb-explorer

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

- [x] **T-1** Add `ChatProperties` (`knowledge.chat.*` with the design's defaults) and the request/event records (`ChatMessage`, `ChatEvent` Text/Tool/Done/Error, `ChatStatus`) in `io.kbserver.chat`; add the commented `knowledge.chat` block to `application.yml` (AC-2, AC-4, AC-5)
  - files: kb-server/src/main/java/io/kbserver/chat/ChatProperties.java, kb-server/src/main/java/io/kbserver/chat/ChatMessage.java, kb-server/src/main/java/io/kbserver/chat/ChatEvent.java, kb-server/src/main/java/io/kbserver/chat/ChatStatus.java, kb-server/src/main/resources/application.yml
  - verify: `cd kb-server && ./gradlew compileJava` passes
- [x] **T-2** Write failing `ChatSourcesTest` (citations from search/related results, read path unless `Error:`, anchors dropped, unknown and escaping paths dropped, de-duplicated first-seen order), then implement `ChatSources` (AC-1, AC-6)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatSourcesTest.java, kb-server/src/main/java/io/kbserver/chat/ChatSources.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatSourcesTest'` passes
- [x] **T-3** Write failing `KnowledgeChatServiceTest#searchThenReadStreamsTextAndListsSources` with a scripted fake `ChatModel` over a `@TempDir` repository, then implement `ChatPrompts.system()` and `KnowledgeChatService.chat` (stream per step, aggregate, run tools on boundedElastic, `Done` with sources) (AC-1)
  - files: kb-server/src/test/java/io/kbserver/chat/KnowledgeChatServiceTest.java, kb-server/src/test/java/io/kbserver/chat/ScriptedChatModel.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java, kb-server/src/main/java/io/kbserver/chat/ChatPrompts.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.KnowledgeChatServiceTest.searchThenReadStreamsTextAndListsSources'` passes
- [x] **T-4** Write failing `#sendsSystemPlusLast21Messages` and `#truncatesLongMessages`, then implement the history and message bounds (AC-4)
  - files: kb-server/src/test/java/io/kbserver/chat/KnowledgeChatServiceTest.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.KnowledgeChatServiceTest'` passes
- [x] **T-5** Write failing `#stopsAtStepLimitWithIncomplete`, then implement the step limit and tool-result truncation (AC-5)
  - files: kb-server/src/test/java/io/kbserver/chat/KnowledgeChatServiceTest.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.KnowledgeChatServiceTest'` passes
- [x] **T-6** Write failing `#readOutsideRepositoryIsToolErrorAndNoSource` (`../secret.md` with a real file beside the repo, an absolute path; unknown tool name), then make tool errors feed back as `Error:` results (AC-6)
  - files: kb-server/src/test/java/io/kbserver/chat/KnowledgeChatServiceTest.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.KnowledgeChatServiceTest'` passes
- [x] **T-7** Write failing `#modelFailureEndsWithErrorEvent`, then map model errors to one `Error` event with WARN logging (AC-7)
  - files: kb-server/src/test/java/io/kbserver/chat/KnowledgeChatServiceTest.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.KnowledgeChatServiceTest'` passes
- [x] **T-8** Write failing `ChatApiControllerTest` (status and 503 when disabled or without model, 400 for invalid conversations, SSE text events then one `done`), then implement `KnowledgeChatService.status()`, `ChatApiController` with Problem+JSON handlers, and `ChatConfig` wiring the tool callbacks (AC-1, AC-2, AC-3)
  - files: kb-server/src/test/java/io/kbserver/chat/ChatApiControllerTest.java, kb-server/src/main/java/io/kbserver/chat/ChatApiController.java, kb-server/src/main/java/io/kbserver/chat/ChatConfig.java, kb-server/src/main/java/io/kbserver/chat/KnowledgeChatService.java
  - verify: `cd kb-server && ./gradlew test --tests 'io.kbserver.chat.ChatApiControllerTest'` passes
- [x] **T-9** Confirm the application context and transport profiles still start with chat wired (stdio without the controller, local/dev with it) and the whole kb-server suite is green (AC-2)
  - files: kb-server/src/test/java/io/kbserver/TransportProfilesTest.java
  - verify: `cd kb-server && ./gradlew check` passes
- [x] **T-10** Write failing `src/okf/chat.test.ts` (`parseSse` incl. split chunks, `chatSession` reducer incl. late events after `cleared`/`stopped`, `historyFor` 10 exchanges + question, `summariseQuestion`), then implement `src/okf/chat.ts` (AC-8, AC-9, AC-10)
  - files: kb-explorer/src/okf/chat.test.ts, kb-explorer/src/okf/chat.ts
  - verify: `cd kb-explorer && node --test src/okf/chat.test.ts` passes
- [x] **T-11** Add `kbApi.chatStatus()` and `kbApi.chat(messages, signal, onEvent)` (fetch POST, stream reader, Problem `detail` on non-2xx) with tests in `api.test.ts` (AC-7, AC-8, AC-11)
  - files: kb-explorer/src/services/api.ts, kb-explorer/src/services/api.test.ts, kb-explorer/src/types/index.ts
  - verify: `cd kb-explorer && node --test src/services/api.test.ts` passes
- [x] **T-12** Write failing `ChatPanel.test.tsx` (ask/stream Markdown/open source with `?doc=`, Stop, Clear, Summarise, unavailable, incomplete note, inline stream error with the tree still usable), then implement `ChatPanel.tsx` and the header Chat toggle and right-aside swap in `App.tsx` (AC-5, AC-7, AC-8, AC-9, AC-10, AC-11)
  - files: kb-explorer/src/components/ChatPanel.test.tsx, kb-explorer/src/components/ChatPanel.tsx, kb-explorer/src/App.tsx
  - verify: `cd kb-explorer && npx vitest run src/components/ChatPanel.test.tsx` passes
- [x] **T-13** Add the unbuffered `/api/kb/chat` location to `nginx.conf`; run the full kb-explorer suite, lint and type-check (AC-8)
  - files: kb-explorer/nginx.conf
  - verify: `cd kb-explorer && npm test && npx tsc -b && npx eslint src` pass
- [x] **T-14** Configuration and docs: compose `KNOWLEDGE_CHAT_ENABLED`/`KNOWLEDGE_CHAT_MODEL`, `.env.example`, root README, kb-server README (REST API, Chat, configuration, code map), kb-explorer README (chat panel) (P-08)
  - files: docker-compose.yml, .env.example, README.md, kb-server/README.md, kb-explorer/README.md
  - verify: `node tools/docs-check/docs-check.mjs` passes
- [x] **T-15** Run spec verify
  - verify: `node specs/tools/spec.mjs verify KS-0012` exits 0


## Notes

- kb-server tasks (T-1–T-9) come first; kb-explorer only depends on the contract in design.md, so T-10–T-13 could run in parallel.
- A manual end-to-end check against a real Ollama chat model is recorded in verification.md (design risk: streaming + tool-call aggregation).
- T-3–T-7 all change `KnowledgeChatService`: their tests were written together in `KnowledgeChatServiceTest` (red: the class did not exist), then the service was implemented and each test made green; `#truncatesToolResults` was added for the tool-result bound of T-5.
- T-9 extended `KbServerApplicationTests` (chat wired in the dev profile and off by default) rather than `TransportProfilesTest`, whose subject is the transport properties.
- T-11's verify was `npx vitest run src/services/api.test.ts`; `api.test.ts` is a `node --test` suite (vitest only takes `*.test.tsx`), so the verify is `node --test` on it.
- Reopened after verify: the end-to-end check against Ollama (`gemma4:e4b`) failed with a `ClassCastException` (generic `ToolCallingChatOptions` given to `OllamaChatModel`). Fixed test-first in `KnowledgeChatService#options` (see design, Alternatives & Decisions); the check then passed: tool calls `getKnowledgeBaseOverview`, `searchKnowledgeBase`, `readKnowledgeBase`, 121 text events, `done` with `sample/concepts/late-fees.md`.
