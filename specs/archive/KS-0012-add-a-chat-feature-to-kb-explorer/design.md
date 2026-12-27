# Design — KS-0012: Add a chat feature to kb-explorer

> **Stage 2 of 3 — how.** Concrete enough that the plan can be written without re-reading the
> code, and checked line by line against the architecture policies. Write "None — <reason>" for a
> section that genuinely does not apply.

## Context

- **kb-server** (`kb-server/src/main/java/io/kbserver`):
  - `api/KnowledgeApiController.java`: the REST API under `/api/kb`, `@Profile({"local","dev"})`
    (the profiles that run the reactive web server), `@CrossOrigin` for the Vite dev ports, and
    Problem+JSON for errors through an `@ExceptionHandler`. Its test, `api/KnowledgeApiControllerTest`,
    binds the controller with `WebTestClient.bindToController(...)` over a `@TempDir` repository.
  - `kb/KnowledgeBaseTools.java` (`searchKnowledgeBase`, `readKnowledgeBase`,
    `getKnowledgeBaseOverview`) and `kb/RelatedKnowledgeTool.java` (`getRelatedKnowledge`): the
    Spring AI `@Tool` methods. They return Markdown and report problems as `Error: …` text rather
    than throwing. `readKnowledgeBase` resolves paths through
    `DocumentRepository.readResolved`, which refuses `..`, absolute paths and paths outside every
    repository (P-02). `kb/McpToolsConfig.java` builds a `MethodToolCallbackProvider` over these
    objects (plus `HealthTools.ping`) for the MCP server.
  - Spring AI 2.0.0 with `spring-ai-starter-model-ollama` is already a dependency, used today only
    for embeddings (`index/EmbeddingService.java`, which degrades to BM25 when Ollama is down). The
    same starter auto-configures an Ollama `ChatModel` bean; nothing uses it yet.
- **kb-explorer** (`kb-explorer/src`):
  - `App.tsx`: header (logo/home link, `SearchBar`), the tree aside, `main` (document or search
    results), and the right aside (`TableOfContents`, `RelationsPanel`, `LinksPanel`) when a
    document is open. `handleSelectDoc(path, anchor)` opens a document and pushes `?doc=`.
  - `okf/searchSession.ts`: a pure reducer with `request` numbering, tested by `node --test` in
    `searchSession.test.ts`. The chat state follows this pattern.
  - `services/api.ts`: the fetch client for `/api/kb`; `DocumentViewer.tsx` renders Markdown with
    `react-markdown` + `remark-gfm`.
  - `nginx.conf` proxies `/api/` (buffered) and `/mcp` (unbuffered, for streaming).
- **Reference implementation:** developer-cockpit SPEC-0062: `KbChatPanel.tsx` (panel, sources,
  Stop/Clear/Summarise), `stores/kbChat.ts` (history of 10 exchanges, `KB_CHAT_MAX_MESSAGES = 21`),
  `lib/kbChatSources.ts` (sources from tool events only, de-duplicated, first-seen order),
  `main/ai/prompts.ts#kbChatSystem` (system prompt).
- Read: `specs/project.md`, `specs/policies/architecture-policies.md`, `kb-server/README.md`
  (REST API, configuration), `kb-explorer/README.md`, root `README.md`, `docker-compose.yml`.

## Approach

Model calls run in kb-server, with the existing KB tool methods as the model's tools, in a tool loop
the server drives itself (so it can count steps and record sources). kb-explorer streams the answer
over `fetch` and renders it in a new chat panel.

```mermaid
sequenceDiagram
  participant UI as kb-explorer ChatPanel
  participant C as ChatApiController
  participant S as KnowledgeChatService
  participant M as ChatModel (Ollama)
  participant T as KB tools
  UI->>C: POST /api/kb/chat {messages}
  C->>C: validate (400) / available? (503)
  C->>S: chat(messages)
  loop at most maxSteps tool calls
    S->>M: stream(system + bounded history + tool results)
    M-->>S: text deltas / tool calls
    S-->>UI: event: text {text}
    S->>T: execute tool call (boundedElastic)
    S-->>UI: event: tool {name}
  end
  S-->>UI: event: done {sources, incomplete}
```

**kb-server, new package `io.kbserver.chat`:**

- `ChatProperties` (`@ConfigurationProperties("knowledge.chat")`, record): `enabled` (default
  `false`), `model` (default empty: the Ollama starter's `spring.ai.ollama.chat.options.model`),
  `maxSteps` (default `8`), `maxHistoryMessages` (default `21`), `maxMessageChars` (default `8000`),
  `maxToolResultChars` (default `20000`). Registered via `@EnableConfigurationProperties` on
  `ChatConfig`.
- `ChatConfig` (`@Configuration`): a `KnowledgeChatService` bean built from
  `ObjectProvider<ChatModel>`, the four KB tool callbacks, `DocumentRepository` and `ChatProperties`.
  The tool callbacks come from `MethodToolCallbackProvider.builder().toolObjects(knowledgeBaseTools,
  relatedKnowledgeTool)`: the same methods the MCP server exposes, minus `ping`.
- `ChatPrompts.system()`: the system prompt, after the cockpit's `kbChatSystem`, repository-neutral
  (P-01): search the knowledge base with the tools before answering, read the relevant documents,
  answer only from what the tools returned and say so when nothing relevant is found, cite documents
  by the path the tools return (`<repository>/<path>`), be concise, use Markdown.
- `KnowledgeChatService`:
  - `status()` → `ChatStatus(available, model, reason)`: unavailable when `enabled` is false
    (reason "Chat is not enabled: set knowledge.chat.enabled=true and a chat model.") or when no
    `ChatModel` bean exists (reason "No chat model is configured."). It does not contact the model.
  - `chat(List<ChatMessage>) → Flux<ChatEvent>`:
    1. bound the conversation: keep the last `maxHistoryMessages` messages; truncate each to
       `maxMessageChars` (suffix `… (truncated)`); prepend the system message;
    2. step loop: call `chatModel.stream(prompt)` with `ToolCallingChatOptions` (`model` when set,
       `toolCallbacks`); forward each non-empty text delta as `ChatEvent.Text`; collect the step's
       text and tool calls from the chunks (see Alternatives & Decisions, changed during
       implementation);
    3. no tool calls → emit `Done(sources, false)` and complete;
    4. tool calls → if `steps + calls > maxSteps`, emit `Done(sources, true)` and complete; else run
       each call (on `Schedulers.boundedElastic()`, the tools are blocking), emit
       `ChatEvent.Tool(name)`, record sources from it, truncate its result to `maxToolResultChars`,
       append the assistant message and `ToolResponseMessage` to the prompt, repeat;
    5. an unknown tool name gets the tool result `Error: unknown tool <name>.`; a tool that throws
       gets `Error: <message>` (the tools already return `Error:` text for bad input, P-07);
    6. any error from the model (connection refused, HTTP error, timeout) becomes
       `ChatEvent.Error(message)` followed by completion; logged with SLF4J at WARN.
  - **Sources** (`ChatSources`, pure): for each tool call, in order:
    `readKnowledgeBase` → its `path` argument when the result does not start with `Error:`;
    `searchKnowledgeBase` / `getRelatedKnowledge` → every `repository/path.md` citation in the
    result text. Each candidate is normalised (anchor after `#` dropped, `\` → `/`) and kept only if
    it is a document path that `DocumentRepository.listAll()` knows (so `../secret.md` or a path the
    model invented never appears). De-duplicated, first-seen order. The model's own text is never a
    source (as in the cockpit).
- `ChatApiController` (`@RestController`, `@RequestMapping("/api/kb/chat")`,
  `@Profile({"local","dev"})`, the same `@CrossOrigin` list as `KnowledgeApiController`):
  - `GET /status` → `ChatStatus`.
  - `POST /` (`consumes = application/json`, `produces = text/event-stream`): validates
    synchronously and throws `ChatRequestException` (400) or `ChatUnavailableException` (503) before
    any stream is returned; otherwise returns `Flux<ServerSentEvent<ChatEvent>>` with the event name
    `text` | `tool` | `done` | `error`. Exception handlers return Problem+JSON like
    `KnowledgeApiController#unknownRepository`.
- Configuration: `application.yml` gets the `knowledge.chat` block with the defaults above (commented)
  and `spring.ai.ollama.chat.options.model` left to the environment. `docker-compose.yml` passes
  `KNOWLEDGE_CHAT_ENABLED: ${CHAT_ENABLED:-false}` and `KNOWLEDGE_CHAT_MODEL: ${CHAT_MODEL:-}`;
  `.env.example` documents both.

**kb-explorer:**

- `src/okf/chat.ts` (pure, `node --test` in `chat.test.ts`):
  - `ChatTurn` (`id`, `role`, `text`, `sources`, `status`: `streaming|done|stopped|failed`,
    `incomplete`, `error`), `ChatState` (`turns`, `running`, `request`).
  - reducer `chatSession(state, action)` with actions `asked`, `text`, `tool`, `done`, `failed`,
    `stopped`, `cleared`; events for an older `request` are ignored (as in `searchSession`).
  - `historyFor(turns, question)`: the completed exchanges (assistant text non-empty), the last 10,
    as `{role, content}` messages, plus the new question: at most 21 messages.
  - `parseSse(buffer)` → `{events, rest}`: splits `event:`/`data:` blocks on blank lines, keeps a
    partial block as `rest`.
  - `summariseQuestion(path)` → ``Summarise the knowledge base document `<path>`. Read it first.``
- `src/services/api.ts`: `chatStatus()` and `chat(messages, signal, onEvent)` (POST with `fetch`,
  reads `response.body` with a `TextDecoder`, feeds `parseSse`, calls `onEvent` per event; a non-2xx
  response throws with the Problem `detail`). `EventSource` is not used: it cannot POST.
- `src/components/ChatPanel.tsx`: header "Ask the knowledge base" with Clear; "Summarise this
  document" when `selectedDoc` is set; the turns (user turn as text, assistant turn as
  `ReactMarkdown` + `remarkGfm`, then "Sources" as buttons calling `onSelectDoc(path)`); "Searching
  the knowledge base…" while a `tool` event is the latest; the incomplete note; an inline error
  (`role="alert"`); the input with Send, replaced by Stop while running (Stop aborts the
  `AbortController`); when unavailable, input and Send disabled and the status `reason` shown.
- `App.tsx`: a "Chat" toggle button in the header (`aria-pressed`, `MessageSquare` icon). Open, the
  chat panel is the right aside (`w-96`, `aria-label="Chat"`) in place of the TOC/links aside;
  closed, the layout is as today. Chat state lives in `App` (via `useReducer(chatSession)`) so it
  survives closing and reopening the panel and opening documents.
- `nginx.conf`: `location /api/kb/chat` with `proxy_buffering off`, `proxy_http_version 1.1` and
  `proxy_read_timeout 10m`, so events are not held back.

**What-Changes mapping:** endpoints → `ChatApiController`; tool loop, prompt, bounds →
`KnowledgeChatService`, `ChatPrompts`, `ChatSources`; configuration → `ChatProperties`,
`application.yml`, compose; panel, streaming, sources, Stop/Clear/Summarise, unavailable state →
`ChatPanel`, `chat.ts`, `api.ts`, `App.tsx`; docs → the READMEs.

## Contract Changes

Additive REST endpoints only; no MCP tool, `kb://` resource or existing REST response changes.

```yaml
GET /api/kb/chat/status:
  200 application/json:
    { available: boolean, model: string | null, reason: string | null }

POST /api/kb/chat:
  request application/json:
    { messages: [ { role: "user" | "assistant", content: string } ] }   # last one is the question
  200 text/event-stream, events in order:
    event: text   data: { "text": "<delta>" }                 # 0..n
    event: tool   data: { "name": "searchKnowledgeBase" }     # 0..n, interleaved
    then exactly one of:
    event: done   data: { "sources": ["sample/guides/x.md"], "incomplete": false }
    event: error  data: { "message": "<readable reason>" }
  400 application/problem+json   # title "Invalid chat request"; detail names the problem:
                                 # "messages must not be empty", "the last message must be from the user",
                                 # "the question must not be blank", "unknown role 'system' in message 3"
  503 application/problem+json   # title "Chat unavailable"; detail = status reason
```

Configuration (new, all optional):

```yaml
knowledge:
  chat:
    enabled: false            # KNOWLEDGE_CHAT_ENABLED
    model: ""                 # KNOWLEDGE_CHAT_MODEL; empty = spring.ai.ollama.chat.options.model
    max-steps: 8
    max-history-messages: 21
    max-message-chars: 8000
    max-tool-result-chars: 20000
```

## Data & Persistence

None — the conversation is held in the browser (React state) only; kb-server keeps no chat state
and never writes into a repository.

## Events & Messaging

None — no messaging infrastructure. The SSE stream is request-scoped; a client that disconnects
cancels the `Flux`, which cancels the model stream.

## Domain, State & Orchestration

- Request validation (400, no model call): `messages` missing or empty; a message with a role other
  than `user` / `assistant`; the last message not `user`; the last message blank after trim.
- Availability (503, no model call): `knowledge.chat.enabled` false or no `ChatModel` bean.
- Stream states: `streaming → done(incomplete=false|true)` or `streaming → error`. Exactly one
  terminal event; nothing after it.
- Step limit: a step is one tool call. Before running a model response's tool calls, if
  `stepsSoFar + calls > maxSteps`, the stream ends with `done(incomplete=true)` and the calls are
  not run.
- UI turn states: `streaming → done | stopped | failed`. Stop aborts the fetch and marks the turn
  `stopped` keeping its text; Clear empties turns and increments `request` so late events of an
  aborted run are ignored.

## Alternatives & Decisions

- **Decision: model calls in kb-server** — rejected: calling a model provider from the browser
  (needs a key in the static app or a CORS-open model server, both unsafe); a separate chat
  backend service (one more component to run and deploy, P-06).
- **Decision: Ollama through the existing `spring-ai-starter-model-ollama`** — no new Gradle
  dependency; the code depends on the provider-neutral `ChatModel`, so another Spring AI provider
  can be added later by configuration. Rejected for now: Anthropic/OpenAI starters (new dependency
  and secret handling; out of scope per proposal).
- **Decision: server-driven tool loop (the model returns tool calls, the service runs them)** — rejected: Spring
  AI's internal tool execution through `ChatClient`, because it neither bounds the number of tool
  calls per request nor exposes the tool calls/results needed for sources.
- **Decision: tools are the existing `@Tool` methods in-process** — rejected: the chat calling the
  server's own `/mcp` endpoint over HTTP (needless hop and transport code).
- **Decision: SSE over `fetch` POST** — rejected: `EventSource` (GET only, the conversation does not
  fit a URL); WebSocket (bidirectional channel not needed, nginx/WebFlux setup heavier); a single
  non-streamed JSON response (local models are slow, the user would wait with no feedback).
- **Decision: no new npm dependency** — the SSE parser is ~20 lines in `chat.ts`; Markdown uses the
  existing `react-markdown`/`remark-gfm`. Rejected: `@microsoft/fetch-event-source`.
- **Decision: chat panel replaces the right aside while open** — rejected: a fourth column (too
  narrow at common widths), a modal (hides the document a source opens).
- **Decision: chat off by default** — existing deployments are unchanged and do not need a chat
  model pulled.
- **Changed during implementation: no `internalToolExecutionEnabled`, no `MessageAggregator`** —
  in Spring AI 2.0 `ToolCallingChatOptions` has no `internalToolExecutionEnabled` flag, and
  `OllamaChatModel` only resolves the tool definitions and returns the model's tool calls; it does
  not execute them (execution moved to `ChatClient` advisors). The server-driven loop therefore
  needs no flag: `ToolCallingChatOptions.builder().toolCallbacks(…).model(…)`. The service collects
  each step's text and tool calls from the streamed chunks itself instead of using
  `MessageAggregator`, which keeps the loop independent of how a provider spreads tool calls over
  chunks. Behaviour and contract unchanged.
- **Changed during implementation (found by the end-to-end check): the step options start from the
  model's own options** — `OllamaChatModel` casts the prompt's options to `OllamaChatOptions`, so a
  generic `ToolCallingChatOptions` fails with a `ClassCastException`. The service now takes
  `chatModel.getOptions()` and, when it is a `ToolCallingChatOptions`, `mutate()`s it and adds the
  tools and the configured model; otherwise it falls back to `ToolCallingChatOptions.builder()`. This
  stays provider-neutral. `ScriptedChatModel` now refuses other option types, as Ollama does, and
  `KnowledgeChatServiceTest#usesTheModelsOwnOptionsWithTheToolsAndTheConfiguredModel` covers it.

## Risks & Mitigations

- **Spring AI streaming + tool-call aggregation details differ from expectation** (e.g. Ollama
  returns tool calls only in the final chunk): mitigated by aggregating the whole step before acting
  on tool calls; the service is tested against a scripted fake `ChatModel`, and a manual check
  against a real Ollama model is part of verification. If `stream()` proves unworkable, fall back to
  `call()` per step and emit the step text as one `text` event (still meets AC-1); record it here.
- **Small local models ignore tools or loop**: the step limit ends the loop (AC-5); the prompt
  requires search first.
- **Large tool results blow the context**: tool results truncated to `maxToolResultChars`; history
  bounded (AC-4).
- **Blocking tool calls on the event loop**: tools run on `boundedElastic`.
- **nginx buffering the stream**: dedicated unbuffered location for `/api/kb/chat`.
- **Unauthenticated compute use**: off by default; documented in the README as for a trusted network
  (accepted in the proposal).
- **Path escape via the model**: tools already confine paths; sources only list documents the
  repository knows (AC-6).

## Test Strategy

| AC | Level (unit / web-mvc / integration / e2e) | Test class#method | What it asserts |
|---|---|---|---|
| AC-1 | unit + web | `io.kbserver.chat.KnowledgeChatServiceTest#searchThenReadStreamsTextAndListsSources`; `io.kbserver.chat.ChatApiControllerTest#postStreamsTextEventsThenOneDone` | Scripted fake `ChatModel` calls search then read on a `sample/…` doc of a `@TempDir` repository: text events, then one `done` with that path once, `incomplete=false`; over HTTP the content type is `text/event-stream` and the last event is `done` |
| AC-2 | web | `ChatApiControllerTest#statusUnavailableWhenDisabled`, `#postReturns503WhenDisabled`, `#statusUnavailableWithoutChatModel` | `available:false` + reason; POST 503 Problem+JSON; the fake model records no call |
| AC-3 | web | `ChatApiControllerTest#rejectsInvalidConversations` (parameterised: empty, last assistant, blank question, unknown role) | 400 Problem+JSON with the detail text; no model call |
| AC-4 | unit | `KnowledgeChatServiceTest#sendsSystemPlusLast21Messages`, `#truncatesLongMessages` | Captured prompt: system + exactly the last 21 messages; a 20 000-char message arrives cut to `maxMessageChars` + suffix |
| AC-5 | unit + vitest | `KnowledgeChatServiceTest#stopsAtStepLimitWithIncomplete`; `kb-explorer/src/components/ChatPanel.test.tsx` → "shows the incomplete note" | Fake model calling a tool forever: tool events ≤ 8, then `done` with `incomplete=true`; the panel shows the note |
| AC-6 | unit | `KnowledgeChatServiceTest#readOutsideRepositoryIsToolErrorAndNoSource`; `io.kbserver.chat.ChatSourcesTest#keepsOnlyKnownDocuments` | Model reads `../secret.md` and an absolute path: the tool result fed back starts with `Error:`, a real file outside the repo is not in any message, sources empty, stream ends with `done` |
| AC-7 | unit + vitest | `KnowledgeChatServiceTest#modelFailureEndsWithErrorEvent`; `ChatPanel.test.tsx` → "shows a stream error inline and the app stays usable" | Fake model `Flux.error(ConnectException)` → one `error` event with a readable message; the panel shows a `role="alert"`; tree still opens a document |
| AC-8 | vitest + node | `ChatPanel.test.tsx` → "asks, streams Markdown and opens a source"; `src/okf/chat.test.ts` (`parseSse`, reducer) | Mocked `kbApi.chat` emits text deltas and `done`; user turn, rendered Markdown (e.g. `<strong>`), Sources button; click → document shown and `?doc=` set |
| AC-9 | vitest + node | `ChatPanel.test.tsx` → "Stop aborts and keeps the partial answer", "Clear empties the conversation"; `chat.test.ts` (`historyFor`, late events ignored after `cleared`) | AbortSignal aborted, input enabled, partial text kept; after Clear no turns and the next call gets one message |
| AC-10 | vitest + node | `ChatPanel.test.tsx` → "Summarise sends a question naming the open document"; `chat.test.ts` (`summariseQuestion`) | With a document open the button sends a question containing its path, shown as the user turn |
| AC-11 | vitest | `ChatPanel.test.tsx` → "disables input and shows the reason when chat is unavailable" | `chatStatus` → `available:false, reason`; input and Send disabled; reason text visible |

Existing suites stay green: `KnowledgeApiControllerTest`, `TransportProfilesTest` (the chat
controller is absent in stdio mode), `RepositoryNeutralityTest`, `App.test.tsx`, `styleRules.test.ts`.

## Policy Compliance

| Policy | Title | Status | How / Justification |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | comply | System prompt and code name no repository; tests use a `@TempDir` / sample lending-library document; `RepositoryNeutralityTest` keeps running |
| P-02 | Knowledge repositories are read-only and confined | comply | The chat only calls the existing read-only tools, which resolve paths through `DocumentRepository.readResolved`; sources are filtered to known documents; AC-6 test for `..` and absolute paths |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | comply | Two new endpoints only; no existing tool, URI, path or response field changes |
| P-04 | Retrieval changes are measured | n/a | No change to indexing, chunking, ranking or search parameters; the chat calls the existing search tool |
| P-05 | Test first, every acceptance criterion is proven by an automated test | comply | Every AC mapped above to JUnit / node / vitest tests, written before the code per tasks.md |
| P-06 | Simplicity and dependencies | comply | No new Gradle or npm dependency (Ollama starter, react-markdown already present); no new service; decisions recorded above |
| P-07 | Observability and errors | comply | SLF4J logging (`[API] POST /api/kb/chat`, WARN on model errors); 400/503 as Problem+JSON; tool failures returned as `Error:` tool results; mid-stream failures as an `error` event |
| P-08 | Documentation follows behaviour | comply | kb-server README (REST API, configuration), kb-explorer README (chat panel), root README + `.env.example` + compose (enable chat); follow-up note for consumer repositories |

## Knowledge Base Updates

- `kb-server/README.md`: REST API table (`/api/kb/chat/status`, `/api/kb/chat`), a "Chat" subsection
  (tool loop, limits, Ollama model requirement: a model with tool calling), Configuration
  (`knowledge.chat.*`), Code map (`io.kbserver.chat`).
- `kb-explorer/README.md`: features (chat panel, sources, Stop/Clear/Summarise, unavailable state)
  and the nginx streaming location.
- `README.md` (root) and `.env.example`: `CHAT_ENABLED` / `CHAT_MODEL`, pulling a chat model into
  Ollama.
- No pages under a knowledge repository change (this repository has no knowledge-base pages of its
  own; the sample repository is unaffected).
