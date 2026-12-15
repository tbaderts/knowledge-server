# Proposal — KS-0012: Add a chat feature to kb-explorer

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Goal (ticket.md): "lets add a chat feature in kb-explorer similar to the one in developer cockpit".

Today kb-explorer can only browse and search: a reader with a question ("how are overdue loans
handled?") has to run searches, open several documents and assemble the answer themselves. The
developer cockpit already has a knowledge-base chat (its SPEC-0062 / SPEC-0065,
`developer-cockpit/src/renderer/views/knowledge-base/KbChatPanel.tsx`): a question goes to a
language model that uses this server's MCP tools (`searchKnowledgeBase`, `readKnowledgeBase`,
`getKnowledgeBaseOverview`), the answer is Markdown, and it lists the documents the tools used as
links that open the document. Clear, Stop and "Summarise this document" are offered.

kb-explorer is a static browser app with no model access and no place to hold an API key, so the
cockpit's approach (an Electron main process calling the model) cannot be copied as is: the model
call has to happen in kb-server, which already has the KB tools in-process and already depends on
Spring AI with Ollama (for embeddings). Users of kb-explorer without the cockpit (anyone running the
Docker Compose setup) get no conversational access to the knowledge base if nothing changes.

## What Changes

- **kb-server, new REST endpoints (additive):**
  - `GET /api/kb/chat/status`: whether chat is available, the model, and a reason when it is not.
  - `POST /api/kb/chat`: takes the conversation (user/assistant messages) and streams the answer
    as server-sent events: text deltas, then one final event with the sources (document paths
    `<repository>/<path>` the tools found or read, de-duplicated, in first-seen order) and whether
    the answer stopped at the tool-step limit. Errors are Problem+JSON (P-07).
  - The model answers only through this server's KB tools (search, read, overview, related), with a
    system prompt that tells it to search first, answer only from tool results and cite paths.
- **kb-server, new configuration:** `knowledge.chat.*` (enabled flag, chat model, step limit) on
  top of the existing `spring.ai.ollama.*`. Chat is **off by default**: an existing deployment
  behaves as today until it sets a chat model.
- **kb-explorer, new chat panel** opened from a "Chat" button in the header:
  - ask a question; the answer streams in as Markdown, followed by its sources as links that open
    the document in the viewer;
  - the conversation is kept in the browser for the session; up to 10 earlier exchanges are sent
    with each new question;
  - Stop (cancels the running answer), Clear (empties the conversation), and "Summarise this
    document" when a document is open;
  - when chat is unavailable, the input is disabled and the reason is shown.
- Documentation: kb-server README (endpoints, configuration), kb-explorer README (chat panel), root
  README and `docker-compose.yml` (how to enable chat with an Ollama chat model).

No breaking change: every existing endpoint, MCP tool and response is unchanged.

## Scope

### In scope

- The two REST endpoints, the tool loop over the existing KB tools, the system prompt, the history
  and step bounds, chat configuration (Ollama chat model through the existing Spring AI starter).
- The kb-explorer chat panel with streaming, sources, Stop, Clear and Summarise.
- Tests for every AC and README / compose updates.

### Out of scope

- Hosted model providers (Anthropic, OpenAI) and API-key handling: deferred; Ollama runs locally
  and needs no secret (see Open Questions).
- The cockpit's "Run details" / per-source match details (SPEC-0065 trace view): deferred to a
  follow-up ticket.
- Persisting conversations on the server or across browser reloads; several conversations.
- Authentication or rate limiting of the endpoint (kb-server's REST API has none today).
- Exposing chat as an MCP tool, or any change to the existing MCP tools.
- Usage / cost accounting.

## Acceptance Criteria

- **AC-1** — Given chat is enabled and a model that calls `searchKnowledgeBase` and then
  `readKnowledgeBase` on `sample/<path>.md` before answering, when a client posts one user
  question to `POST /api/kb/chat`, then the response is `text/event-stream` carrying the answer text
  in one or more text events and ends with exactly one final event whose `sources` list
  `sample/<path>.md` (each path once, in first-seen order) and whose `incomplete` is `false`.
- **AC-2** — Given chat is not enabled (or no chat model is configured), when a client calls
  `GET /api/kb/chat/status`, then it returns `available: false` with a non-empty `reason`, and
  `POST /api/kb/chat` returns `503` Problem+JSON without calling a model.
- **AC-3** — Given chat is enabled, when a client posts a conversation that is empty, whose last
  message is not from the user, whose last question is blank, or that has a message with an unknown
  role, then the response is `400` Problem+JSON naming the problem and no model is called.
- **AC-4** — Given a conversation of more than 21 messages, when it is posted, then the model
  receives the system prompt plus only the last 21 messages (10 earlier exchanges and the new
  question), and no message longer than the configured per-message limit reaches the model untruncated.
- **AC-5** — Given a model that keeps calling tools, when the configured step limit (default 8 tool
  calls) is reached, then the stream ends with a final event whose `incomplete` is `true`, and
  kb-explorer shows a note that the answer may be incomplete.
- **AC-6** — Given the model asks the read tool for a path outside every repository (`../secret.md`,
  an absolute path), when the tool runs, then it returns a tool error, no file outside the
  repositories is read, and the stream still ends with its final event (P-02).
- **AC-7** — Given the model fails or the model server is unreachable after the stream started,
  when the error occurs, then the stream ends with an error event carrying a readable message, and
  kb-explorer shows it inline in the chat panel while the tree, search and viewer stay usable.
- **AC-8** — Given kb-explorer with chat available, when the user opens the chat panel and asks a
  question, then the question appears as a user turn, the answer appears as rendered Markdown as it
  streams, and its sources appear as links; clicking a source opens that document in the viewer and
  sets `?doc=<path>` in the address bar.
- **AC-9** — Given an answer is streaming, when the user presses Stop, then the request is aborted
  and the input is enabled again with the partial answer kept; and given a conversation, when the
  user presses Clear, then all turns are removed and the next question is sent without history.
- **AC-10** — Given a document is open and chat is available, when the user presses "Summarise this
  document", then a question naming that document's path is sent and appears as the user turn.
- **AC-11** — Given `GET /api/kb/chat/status` reports `available: false`, when the chat panel is
  open, then the question input and Send are disabled and the reason is shown.

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server (endpoints, chat service, configuration), kb-explorer (chat panel, API client); docs-check via impacts |
| Contracts (OpenAPI / Avro) | Additive: `GET /api/kb/chat/status`, `POST /api/kb/chat` (SSE). No MCP tool or existing REST change. |
| Data (tables, migrations) | None; conversations live in the browser only |
| Events / Kafka topics | None |
| Consumers (oms-ui, downstream) | None broken. A deployment that wants chat sets a chat model and pulls it into Ollama (follow-up note for consumer repositories, P-08) |
| Knowledge base | kb-server README (REST API, configuration), kb-explorer README (features), root README and docker-compose.yml (enabling chat) |

## Open Questions

- [resolved] Where does the model call run? → kb-server, behind a REST endpoint. kb-explorer is a
  static app and must not hold model credentials; kb-server already has the tools and Spring AI.
- [resolved] Which model provider? → assumption: Ollama only, through the
  `spring-ai-starter-model-ollama` dependency kb-server already has (no new library, no secret).
  Hosted providers can be added later as further `knowledge.chat` options without changing the
  endpoint. **Reviewer: confirm Ollama-only is acceptable for the first version.**
- [resolved] Default model? → assumption: none is enabled by default (`knowledge.chat.enabled:
  false`); the README and compose file suggest a tool-calling model (e.g. `qwen3` / `llama3.1`).
  Cheap to change.
- [resolved] Where is history kept and how much is sent? → assumption: in the browser, last 10
  exchanges plus the new question (the cockpit's `KB_CHAT_MAX_MESSAGES = 21`).
- [resolved] Is an unauthenticated chat endpoint acceptable? → assumption: yes, like the rest of
  kb-server's REST API, which is meant for a local or trusted network; it is read-only (P-02) and
  off by default. **Reviewer: confirm, since a chat endpoint costs model compute per call.**
- [deferred] Run details / source match details (cockpit SPEC-0065) → a separate follow-up; the
  core chat is useful without them.
