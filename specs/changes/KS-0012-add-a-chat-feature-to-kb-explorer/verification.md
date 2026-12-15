# Verification — KS-0012: Add a chat feature to kb-explorer

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

Test reports: kb-server `kb-server/build/test-results/test/TEST-*.xml` from the run in
`evidence/kb-server-1.log` (258 tests, 0 failures, 0 skipped). kb-explorer: `evidence/kb-explorer-1.log`
(node: 87 pass, 0 fail; vitest: 4 files, 43 tests passed).

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | Question streams text, ends with one `done` listing the read document once | `KnowledgeChatServiceTest#searchThenReadStreamsTextAndListsSources`, `ChatApiControllerTest#postStreamsTextEventsThenOneDone` (content type `text/event-stream`, `done` last and once, exact `done` JSON), `ChatSourcesTest` (6 tests) (evidence/kb-server-1.log). Manual end-to-end check against Ollama `gemma4:e4b`: tool events overview → search → read, 121 text events, `done` `{"sources":["sample/concepts/late-fees.md"],"incomplete":false}` | PASS |
| AC-2 | Disabled / no model: status `available:false` + reason, POST 503 Problem+JSON, no model call | `ChatApiControllerTest#statusUnavailableWhenDisabled`, `#postReturns503WhenDisabled`, `#statusUnavailableWithoutChatModel`; `KbServerApplicationTests#chatIsWiredAndOffByDefault` (dev profile context) | PASS |
| AC-3 | Invalid conversations are 400 Problem+JSON, no model call | `ChatApiControllerTest#rejectsInvalidConversations` (empty, missing, last from assistant, blank question, role `system`; exact `detail`, `model.prompts` empty) | PASS |
| AC-4 | System prompt + last 21 messages; long messages cut | `KnowledgeChatServiceTest#sendsSystemPlusLast21Messages`, `#truncatesLongMessages` (plus `#truncatesToolResults`) | PASS |
| AC-5 | Step limit ends with `incomplete:true`; UI note | `KnowledgeChatServiceTest#stopsAtStepLimitWithIncomplete` (default 8 and configured 2); `ChatPanel.test.tsx` "shows the incomplete note" | PASS |
| AC-6 | Escaping paths are tool errors, nothing outside read, no source | `KnowledgeChatServiceTest#readOutsideRepositoryIsToolErrorAndNoSource` (`../secret.md`, absolute path, `library/../secret.md`, unknown tool; real secret file beside the repo never reaches the model; `done` with no sources); `ChatSourcesTest#keepsOnlyKnownDocuments`, `#aFailedReadAddsNothing` | PASS |
| AC-7 | Mid-stream model failure: one `error` event; UI shows it inline, app usable | `KnowledgeChatServiceTest#modelFailureEndsWithErrorEvent` (failure after a tool step); `ChatApiControllerTest#aModelFailureIsAnErrorEventWithItsMessage` (HTTP shape `{"message":…}`); `ChatPanel.test.tsx` "shows a stream error inline and the app stays usable" (also a failed request, then the tree opens a document) | PASS |
| AC-8 | Ask in the panel: user turn, streamed Markdown, sources open the document with `?doc=` | `ChatPanel.test.tsx` "asks, streams Markdown and opens a source", "sends earlier exchanges with the next question"; `chat.test.ts` (`parseSse`, reducer); `api.test.ts` (stream parsing across chunk borders, POST body, abort signal) | PASS |
| AC-9 | Stop aborts and keeps the partial answer; Clear removes turns, next question without history | `ChatPanel.test.tsx` "Stop aborts and keeps the partial answer", "Clear empties the conversation"; `chat.test.ts` stop/clear tests (late events ignored) | PASS |
| AC-10 | "Summarise this document" sends a question naming the open document | `ChatPanel.test.tsx` "Summarise sends a question naming the open document"; `chat.test.ts` `summariseQuestion` | PASS |
| AC-11 | Unavailable: input and Send disabled, reason shown | `ChatPanel.test.tsx` "disables input and shows the reason when chat is unavailable" (and "says why when the chat status cannot be read") | PASS |

## Goal Assessment

Goal: "lets add a chat feature in kb-explorer similar to the one in developer cockpit".

kb-explorer now has a Chat panel matching the cockpit's `KbChatPanel` in what a user sees:
- questions answered from the knowledge base through its tools, rendered as Markdown;
- the documents the tools used listed as links that open the document;
- Stop, Clear and "Summarise this document";
- an unavailable state that gives the reason;
- 10 exchanges of history sent with each question.

It works against a real model: the end-to-end check against Ollama `gemma4:e4b` gave an answer
grounded in the right document, with that document as its source. That check also found the one
real defect: a `ClassCastException` with Ollama's options type. It was fixed test-first and the
check was then repeated.

The model call runs in kb-server rather than in the client, which is the necessary difference for a
browser app.

Left out on purpose, as the proposal states:
- hosted providers (Anthropic/OpenAI) and API keys: Ollama only;
- the cockpit's "Run details" and per-source match details;
- conversations surviving a page reload.

Small differences from the cockpit:
- Clear works while an answer runs, and aborts it (the cockpit disables Clear then).
- The activity line names the tool in use ("Searching the knowledge base…") where the cockpit shows
  "Thinking…".

Neither is a gap against the goal.

The last code change came after the end-to-end check, so that check did not run on it. The change
sent tool events before the tools run instead of after. It is covered by the unit and HTTP tests
above, which ran on the final code, and does not affect the options fix that the check proved.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | The prompt (`ChatPrompts`) and the code name no repository. Tests use a `@TempDir` lending-library repository. `RepositoryNeutralityTest` passed. |
| P-02 | Knowledge repositories are read-only and confined | PASS | The chat only calls the existing read-only tool methods. Paths are resolved by `DocumentRepository.readResolved`. Sources are filtered to known document paths. AC-6 tests the escapes. Nothing writes to disk. |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | The change adds `GET /api/kb/chat/status` and `POST /api/kb/chat`. No MCP tool, `kb://` resource or existing REST response changed. |
| P-04 | Retrieval changes are measured | N/A | No change to indexing, chunking, ranking or search parameters. |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Every AC maps to the tests above, which ran on the final code. Tests were written before the implementation; for T-3 to T-7 they were written together, as tasks.md Notes record. The options bug was reproduced in `ScriptedChatModel` before it was fixed. |
| P-06 | Simplicity and dependencies | PASS | No new Gradle or npm dependency. The chat uses the existing Ollama starter and react-markdown, and adds no new service. Decisions are in design.md. |
| P-07 | Observability and errors | PASS | Logging is SLF4J (`[Chat]`, `[API]`), with WARN on model failure; `R01` passed. 400 and 503 are Problem+JSON. Tool problems go back to the model as `Error:` results. A model failure becomes an `error` event. |
| P-08 | Documentation follows behaviour | PASS | Updated: kb-server README (REST API, Chat section, configuration, code map), kb-explorer README (chat panel, nginx), root README, `.env.example`, `docker-compose.yml` and `application.yml`. docs-check passed. Consumer note: see Follow-ups. |

## Independent Review

The spec-reviewer's verdict was **MET**, on condition that the evidence was refreshed. Its findings:

1. **[major] Stale evidence.** The kb-server check in the first run was up to date, and code
   changed after the reopen. **Fixed:** `spec verify` ran again after the last change. The full
   `gradlew check` executed (49 s, 258 tests).
2. **[minor] Design out of date on the chat options.** **Fixed:** design.md records it under
   "Changed during implementation" (the step options start from the model's own options).
3. **[minor] verification.md not filled in.** **Fixed:** this document.
4. **[minor] No reason shown when the status call itself fails** (server down, or an older server
   without the endpoint). **Fixed:** the panel shows "Chat is unavailable: <error>". Test: "says why
   when the chat status cannot be read".
5. **[minor] `tool` events were sent after the tools ran, and the activity line was not cleared by
   text.** **Fixed:** tool events go out before the tools run, and the reducer clears the activity
   when text arrives (`chat.test.ts`).
6. **[minor] No HTTP-level test of the `error` event's JSON.** **Fixed:**
   `ChatApiControllerTest#aModelFailureIsAnErrorEventWithItsMessage`.

The reviewer also confirmed from bytecode that Spring AI 2.0's `OllamaChatModel` does not run tool
calls itself, so tools are not run twice. It found that the unrelated kb-explorer edits in the
working tree broke nothing.

## Automated Evidence

`evidence/last-run.json`, run at 2026-12-15T15:18:38Z: result **pass**, modules kb-explorer,
docs-check and kb-server.

- Policy check (changes since main): pass, no errors or warnings.
- `npm test` (kb-explorer): exit 0, 9 s (`kb-explorer-1.log`).
- `node docs-check.mjs --root ../..`: exit 0, 1 s (`docs-check-1.log`).
- `npm test` (docs-check): exit 0, 5 s (`docs-check-2.log`).
- `./gradlew check` (kb-server): exit 0, 49 s (`kb-server-1.log`).

## Follow-ups

- **Consumer repositories (P-08):** to offer chat, a deployment sets `CHAT_ENABLED=true` and
  `CHAT_MODEL=<model>` (Docker Compose), or `knowledge.chat.*`. It also pulls a tool-calling model
  into its Ollama. Nothing changes for a deployment that does not.
- Run details / per-source match details as in the cockpit's SPEC-0065 (deferred in the proposal).
- Hosted model providers (Anthropic/OpenAI) behind the same endpoint (deferred in the proposal).
- The root README's architecture diagram (`.github/readme/architecture.svg`) shows Ollama only for
  embeddings; it could show chat as well.
- Disable Clear while an answer runs, if exact parity with the cockpit is wanted.

## Verdict

Verdict: GOAL MET
