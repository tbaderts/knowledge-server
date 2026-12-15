# Proposal — KS-0013: Offer a hosted chat model next to Ollama

> **Stage 1 of 3 — why and what, not how.** The acceptance criteria below are the contract that
> the verify stage checks. If they are vague, the goal cannot be proven met.

## Why

Goal (ticket.md): "lets go with 3. we can try first using ollama with qwen3:4b, I will also create
an API key for claude code". Option 3 was: **Ollama stays the free, offline default and a hosted
model (Anthropic) is an opt-in chosen by configuration.**

KS-0012 added chat over the knowledge base with an Ollama model only. The machine it runs on has a
6 GB GPU that it shares with another local project (speech-to-text and text-to-speech, plus its own
Ollama model):

- `gemma4:e4b` (9.6 GB) does not fit: it ran partly on the CPU and took ~65 s just to reach its third
  tool call.
- `qwen3:4b` (2.5 GB) fits (3.0 GB in VRAM with the embeddings model next to it, 2.1 GB free). It
  answered two test questions correctly with sources, but took 50–69 s, most of it hidden
  "thinking" before the first text (19–34 s).
- Ollama ran it with a **4096-token context**. One `readKnowledgeBase` result may be up to 20 000
  characters (~5 000 tokens), so Ollama silently drops part of the prompt on longer documents: the
  answers get worse without any error.

So the local model needs two settings (context size, thinking off) to be usable, and for better
answers without using the GPU a hosted model must be selectable. Without this, chat quality is
capped by a 6 GB card, and running chat evicts the other project's models.

## What Changes

- **kb-server, chat provider selection (additive configuration):** `knowledge.chat.provider` =
  `ollama` (default, as today) or `anthropic`.
  - `anthropic` uses a Claude model through Spring AI's Anthropic support. The API key comes only
    from the environment (`ANTHROPIC_API_KEY`); it is never in a committed file, the status, an
    error message or a log line.
  - With `anthropic` and no key, the server still starts (MCP and the REST API are unaffected);
    chat reports itself unavailable with a reason naming `ANTHROPIC_API_KEY`.
- **kb-server, Ollama chat settings:** the context size and the thinking switch are configurable.
  The context defaults to 8192 tokens, which fixes the silent truncation. By default, thinking is
  not sent, so the model decides (revised after the benchmark; see below).
- **`GET /api/kb/chat/status`** additionally reports the `provider` (additive field).
- **kb-explorer:** the chat panel names the model and provider in use (e.g. "qwen3:4b · Ollama",
  "claude-haiku-5-5 · Anthropic").
- Documentation and configuration: kb-server README (Chat, Configuration), root README,
  `.env.example` (`CHAT_PROVIDER`, `ANTHROPIC_API_KEY`), `docker-compose.yml`, and the data note
  below.

No breaking change: without new settings the server behaves as after KS-0012 except for the larger
Ollama context, which only changes how the local model is called.

## Scope

### In scope

- Provider selection `ollama` | `anthropic`, the Anthropic model setting, key from the environment.
- Ollama chat context size and thinking settings with the defaults above.
- `provider` in the chat status; the model/provider line in the chat panel.
- Tests for every AC; README, `.env.example` and compose updates.
- A re-run of the `qwen3:4b` benchmark with the new defaults, recorded in verification.md.

### Out of scope

- Other hosted providers (OpenAI, Bedrock, Vertex): the same mechanism can add them later.
- Choosing the provider per request or from the UI; switching without a restart.
- Using the hosted model for embeddings or search (they stay on Ollama / BM25).
- Cost tracking, budgets or rate limiting beyond the existing step and size limits.
- Storing the key anywhere but the environment (no UI to enter it, no secrets store).

## Acceptance Criteria

- **AC-1** — Given no `knowledge.chat.provider` is set and chat is enabled, when the server starts,
  then chat uses the Ollama chat model and `GET /api/kb/chat/status` returns `available: true`,
  `provider: "ollama"` and the configured model.
- **AC-2** — Given `knowledge.chat.provider=anthropic`, an API key and a configured Claude model,
  when a client posts a question to `POST /api/kb/chat`, then the request goes to the Anthropic
  Messages API (observed on a stub server) with that key, that model and the knowledge base tools,
  a tool call it returns is executed, and the stream ends with `done` listing the document read;
  the status reports `provider: "anthropic"` and the model.
- **AC-3** — Given `knowledge.chat.provider=anthropic` and no API key, when the server starts, then
  it starts, the MCP tools and REST API work, `GET /api/kb/chat/status` returns `available: false`
  with a reason naming `ANTHROPIC_API_KEY`, and `POST /api/kb/chat` returns `503` Problem+JSON.
- **AC-4** — Given `knowledge.chat.provider` set to an unknown value, when the server starts, then
  it starts and the chat status is `available: false` with a reason naming the accepted values.
- **AC-5** — Given the default Ollama chat settings, when a question is sent, then the request to
  Ollama (observed on a stub server) carries a context size of 8192 and no thinking setting (the
  model's own default applies); given a configured context size and thinking setting, those are
  sent instead.
- **AC-6** — Given a configured API key, when the status is read, a chat fails at the provider
  (e.g. HTTP 401), or the server logs the chat, then the key appears in no status field, `error`
  event, Problem+JSON body or log line.
- **AC-7** — Given chat is available, when the chat panel opens, then it shows the model and the
  provider from the status (e.g. "qwen3:4b · Ollama").

## Impact

| Area | Impact |
|---|---|
| Modules | kb-server (provider selection, settings, status), kb-explorer (model line); docs-check via impacts |
| Contracts (OpenAPI / Avro) | Additive: `provider` field in `GET /api/kb/chat/status`. No MCP tool or other REST change. |
| Data (tables, migrations) | None |
| Events / Kafka topics | None |
| Consumers (oms-ui, downstream) | None broken. **With `anthropic`, questions and the knowledge base excerpts the tools return are sent to Anthropic**: a deployment serving confidential repositories must decide whether that is allowed (documented). |
| Knowledge base | kb-server README (Chat, Configuration), root README, `.env.example`, `docker-compose.yml` |

## Open Questions

- [resolved] Which hosted provider? → Anthropic (the requester is creating an Anthropic key),
  through Spring AI's Anthropic starter (a new Gradle dependency, justified in the design).
- [resolved] Default Claude model? → assumption: `claude-haiku-5-5` (fast and cheapest; answers
  from retrieved documents need little reasoning), configurable to e.g. `claude-sonnet-5-5`. Cheap
  to change.
- [resolved] Default provider? → `ollama`, as requested ("try first using ollama with qwen3:4b").
  The compose example suggests `CHAT_MODEL=qwen3:4b`.
- [resolved] Ollama defaults → context 8192 (enough for a 20 000-character tool result plus
  prompt). Thinking is **not sent by default** and is configurable. **Revised after implementation**
  (the approved version said "thinking off"). Measured on the RTX 3060 (6 GB) with `qwen3:4b`:
  - Ollama's `qwen3:4b` is Qwen3-4B-2507, a thinking-only model (context 262144, thinking default
    on). With `think=false` it does not stop reasoning: the reasoning appears **in the answer
    text** ("Okay, the user is asking…"). Thinking off is therefore wrong for the model the goal
    names.
  - Thinking left to the model, at context 8192: clean, correct answers with sources, after
    126 s (late fees, reading the whole document) and 107 s (renewals and reservations). At 4096
    the same questions took 50 and 69 s, but long documents were cut.
  - VRAM: `qwen3:4b` takes 3.9 GB at 8192 (2.96 GiB at 4096), plus 0.6 GB for the embeddings
    model. The GPU had 4.5 of 6 GB in use, so it still fits, but with less room for other
    programs.
  - For hybrid models (e.g. the original qwen3), `think-option: false` still works and is
    documented. For faster local answers, the docs will suggest a non-thinking model
    (`qwen3:4b-instruct`, not yet measured here) or the Anthropic provider.

  **Reviewer: approve this revised default, or leave a note if you prefer `think-option: false`
  together with `qwen3:4b-instruct` as the suggested model.**
- [resolved] Where does the key live? → only in the environment / the git-ignored `.env`
  (`ANTHROPIC_API_KEY`). **Reviewer: note it must be an Anthropic API key from the Claude Console,
  not a Claude Code login.**
- [resolved] Is sending knowledge base content to Anthropic acceptable? → assumption: it is the
  deployment's choice. Nothing leaves the machine unless `knowledge.chat.provider=anthropic` and a
  key are set explicitly; the README states what is sent. **Reviewer: please confirm this is
  acceptable for the repositories you serve with it (e.g. the oms knowledge base), or say which must
  stay local.**
