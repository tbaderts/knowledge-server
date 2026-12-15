# Verification — KS-0013: Offer a hosted chat model next to Ollama

> **Is the goal really met?** Every claim here must point to evidence: a passing test, a file in
> `evidence/`, a command output. "Looks right" is not evidence. The gate requires every AC to be
> PASS, every policy reviewed, fresh automated evidence, and the verdict `GOAL MET`.

## Acceptance Criteria Results

Test reports: `kb-server/build/test-results/test/TEST-io.kbserver.chat.*.xml` (all 0 failures, 0
skipped) and `evidence/kb-server-1.log`; kb-explorer in `evidence/kb-explorer-1.log` (87 node + 45
vitest passed). Latest `spec verify` run: 2026-12-15T16:14:51Z.

| AC | Criterion (short) | Evidence | Result |
|---|---|---|---|
| AC-1 | No provider set → Ollama, status available/ollama/model | `ChatProviderOllamaTest#ollamaIsTheDefaultProvider`: full context, exactly one `ChatModel` (an `OllamaChatModel`), status `(true, "ollama", "qwen3:4b", null)`; `ChatProviderEnvironmentTest` (null/blank → ollama); `ChatApiControllerTest#statusAvailableWhenEnabled` (JSON `provider`). Live: `GET /api/kb/chat/status` → `{"available":true,"provider":"ollama","model":"qwen3:4b"}` | PASS |
| AC-2 | Anthropic with key → Messages API with key, model, tools; tool call runs; `done` lists the document | `ChatProviderAnthropicTest#anthropicAnswersThroughTheToolLoop`: real `AnthropicChatModel` against a Messages SSE stub; `x-api-key`, model `claude-haiku-5-5`, the four tools; the `tool_use` (as `input_json_delta`) is executed, the second request carries `tool_result`; the last event is `done` with sources `[sample/concepts/late-fees.md]`; status `anthropic` | PASS |
| AC-3 | Anthropic without key → starts, tools/REST work, reason names `ANTHROPIC_API_KEY`, POST 503 | `ChatProviderMissingKeyTest#startsWithoutKeyAndReportsIt`; `ChatApiControllerTest#anthropicWithoutKeyIsUnavailableAndNamesTheVariable` | PASS |
| AC-4 | Unknown provider → starts, unavailable with the accepted values | `ChatProviderUnknownTest#unknownProviderIsUnavailable`; `ChatApiControllerTest#anUnknownProviderIsUnavailableAndNamesTheChoices`; `ChatProviderEnvironmentTest` (10 cases) | PASS |
| AC-5 (revised, approved 16:12) | Ollama request: context 8192, no thinking setting; configured values sent instead | `ChatProviderOllamaTest#sendsContextSizeAndLeavesThinkingToTheModel` (`num_ctx` 8192, no `think` field; red before the yml change), `ChatProviderOllamaConfiguredTest#sendsConfiguredValues` (4096, `think` true). Live: `ollama ps` shows `qwen3:4b` at CONTEXT 8192 | PASS |
| AC-6 | Key in no status, error event, Problem+JSON or log line | `ChatProviderAnthropicKeyTest#keyNeverLeaks`: the stub's 401 echoes the key; it is absent from the status, the SSE stream (which shows `[redacted]`), a Problem+JSON body and all captured output, and a positive control proves the log was captured; `KnowledgeChatServiceTest#readableRedactsTheKey`; `ApiKeyLogGuardTest` (message, string argument, map argument, exception chain) | PASS |
| AC-7 | Panel shows model and provider | `ChatPanel.test.tsx` "names the model and provider" (`qwen3:4b · Ollama`) and "names a hosted provider" (`claude-haiku-5-5 · Anthropic`) | PASS |

### Benchmark (in scope): `qwen3:4b` on the RTX 3060 Laptop (6 GB), kb-server with `local` profile

| Setting | Late-fees question | Renewals + reservations | VRAM (`ollama ps`, `nvidia-smi`) |
|---|---|---|---|
| KS-0012 baseline: context 4096, think not sent | 50.1 s (first text 19.4 s), correct | 69.0 s, correct (quoted a score) | qwen3:4b 2.96 GiB; GPU 3.9 GB used |
| context 8192, `think=false` (first design) | 38.1 s, but **the reasoning is written into the answer** | – (stopped) | qwen3:4b 3.9 GB; GPU 4.56 GB used |
| context 8192, think not sent (**final default**) | 126.4 s (first text 113.6 s), read the whole document, correct, sources `late-fees.md` | 107.1 s, correct, sources `renewals.md`, `reservations.md` | qwen3:4b 3.9 GB + mxbai 0.6 GB |

Direct Ollama check: `qwen3:4b` (context length 262144, thinking default on = Qwen3-4B-2507) answers
`think=false` with reasoning as content, `think=true` with 1 678 characters in the thinking field
and a clean one-sentence answer. Hence the approved revision of AC-5.

## Goal Assessment

Goal: "lets go with 3. we can try first using ollama with qwen3:4b, I will also create an API key
for claude code" — option 3: Ollama stays the default, a hosted Claude model is an opt-in.

- **Ollama default, tried with `qwen3:4b`:** met. It runs with `qwen3:4b` and was measured on the
  real GPU. Answers are correct and cite their sources, and long documents are no longer cut. But
  it is slow: about 2 minutes per question, because this `qwen3:4b` build always thinks. This is
  measured and documented honestly rather than hidden. The faster local options (a non-thinking
  model, or `think-option: false` for hybrid models) are configuration only.
- **Hosted Claude with the requester's key:** met in code. Selection, the key from the
  environment, the tool loop against the real `AnthropicChatModel`, missing-key handling and key
  secrecy are proven with stub servers. **Not yet tried live:** there is no `ANTHROPIC_API_KEY` in
  `.env` yet (follow-up 1). The requester needs a Claude Console API key, not a Claude Code login;
  this is documented in `.env.example`.
- **Data note:** with `anthropic`, questions and document excerpts go to Anthropic. It is opt-in
  and stated in both READMEs and `.env.example`.

There is no material gap between the goal and what the ACs capture. The live Anthropic check
depends on the requester's key, not on the code.

## Policy Review

| Policy | Title | Result | Notes |
|---|---|---|---|
| P-01 | The server knows no particular knowledge repository | PASS | No repository named in code; tests use `sample/` and temp repositories |
| P-02 | Knowledge repositories are read-only and confined | PASS | Same read-only tools for both providers; sending excerpts to Anthropic is opt-in, approved in the proposal and documented |
| P-03 | MCP tools, resources and REST endpoints evolve compatibly | PASS | Only `provider` added to `GET /api/kb/chat/status`; the kb-explorer type has it optional; KS-0012 settings keep their meaning |
| P-04 | Retrieval changes are measured | N/A | Indexing, ranking and search untouched; embeddings stay on Ollama |
| P-05 | Test first, every acceptance criterion is proven by an automated test | PASS | Every AC traced above; red runs seen for T-2, T-3, T-4, T-9 and T-12 before the code |
| P-06 | Simplicity and dependencies | PASS | One new dependency, `spring-ai-starter-model-anthropic` (BOM 2.0.0), decided in design.md; Logback (used by `ApiKeyLogGuard`) is Boot's default and already present; no new test dependency (JDK `HttpServer` stubs) |
| P-07 | Observability and errors | PASS | SLF4J calls only; unavailable reasons in the status and 503 Problem+JSON; provider failures as `error` events and a WARN line, both with the key redacted |
| P-08 | Documentation follows behaviour | PASS | kb-server README (REST row, Chat: providers, data note, Ollama settings with measurements, caveats; configuration block; code map), root README, kb-explorer README, `.env.example`, `docker-compose.yml`; docs-check 0 errors |

## Independent Review

The spec-reviewer agent reviewed the first implementation: every AC PROVEN, policies PASS. Its
findings and how each was resolved:

1. [major] verification.md empty → written (this document).
2. [major] Benchmark not recorded → run and recorded above. It revealed the `think=false` problem,
   which led to reopening the proposal, approval of the revised AC-5 (2026-12-15 16:12), and
   T-12/T-13.
3. [minor] `ApiKeyLogGuard` only checked string and throwable arguments → it now checks every
   argument's `toString()`; `ApiKeyLogGuardTest` logs a header map.
4. [minor] An explicit `spring.ai.model.chat` bypasses the provider and key checks → kept on
   purpose (an expert override, `ChatProviderEnvironmentTest#anExplicitSelectionIsKept`); the
   README now says it bypasses the checks and to use `knowledge.chat.provider`.
5. [minor] `CHAT_MODEL` left on an Ollama model while switching to Anthropic → documented in the
   kb-server README and `.env.example` (clear it or name a Claude model).
6. [minor] AC-2 source assertion was a substring check → the test now parses the last event and
   asserts `done` with exactly `[sample/concepts/late-fees.md]`.

The AC-5 revision itself (dropping one yml default and changing one assertion) was not reviewed
separately. It is covered by the red/green test run and the full verify.

## Automated Evidence

`evidence/last-run.json`: ran 2026-12-15T16:14:51Z, result **pass**, modules kb-server,
docs-check, kb-explorer. Policy check (changes since main, merge-base e19cbf48): 0 errors, 0
warnings.

- kb-server `./gradlew check`: exit 0, 280 tests, 0 failures (`evidence/kb-server-1.log`).
- docs-check `node docs-check.mjs --root ../..` and `npm test`: exit 0.
- kb-explorer `npm test`: exit 0 (87 node + 45 vitest).

## Follow-ups

1. Add `ANTHROPIC_API_KEY` (a Claude Console key) to `.env`, set `CHAT_PROVIDER=anthropic`, and
   ask one question live to confirm the hosted path end to end.
2. Optionally measure `qwen3:4b-instruct` (non-thinking) as a faster local default suggestion.
3. Consumers: decide per repository whether its content may be sent to Anthropic (e.g. the oms
   knowledge base) before enabling `anthropic` there.

## Verdict

Verdict: GOAL MET
