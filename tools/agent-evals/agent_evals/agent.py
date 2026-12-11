"""Agents under evaluation: what they did (tool calls) and what they answered.

``ClaudeAgent`` runs Claude through the Claude Agent SDK with kb-server as its only tool source.
``ScriptedAgent`` replays a fixed list of tool calls against a real kb-server and returns a fixed
answer: the tests use it, and ``--agent fake`` uses it to check a setup without a model.
"""

from __future__ import annotations

import asyncio
import tempfile
from dataclasses import dataclass, field
from typing import Protocol

from agent_evals.kb import KbClient

MCP_SERVER_NAME = "knowledge"
SYSTEM_PROMPT = (
    "Answer the user's question using the knowledge base tools. "
    "Cite every source you rely on as `repository/path#anchor`."
)


@dataclass(frozen=True)
class ToolCall:
    name: str  # the bare MCP tool name, e.g. "searchKnowledgeBase"
    arguments: dict
    output: str
    is_error: bool = False


@dataclass
class AgentRun:
    answer: str
    tool_calls: list[ToolCall] = field(default_factory=list)
    cost_usd: float | None = None
    error: str | None = None


class Agent(Protocol):
    name: str

    def run(self, question: str) -> AgentRun: ...


def bare_tool_name(name: str) -> str:
    """``mcp__knowledge__searchKnowledgeBase`` → ``searchKnowledgeBase``."""
    return name.split("__")[-1] if name.startswith("mcp__") else name


class ScriptedAgent:
    """Calls the given tools on kb-server in order, then answers ``answer``.

    ``script`` maps each question to ``(calls, answer)``; ``default`` is used for other questions.
    Each call is ``(tool_name, arguments)``; the tool output is whatever kb-server returns.
    """

    name = "scripted"

    def __init__(self, kb: KbClient, script: dict | None = None, default: tuple | None = None) -> None:
        self.kb = kb
        self.script = script or {}
        self.default = default

    def run(self, question: str) -> AgentRun:
        calls, answer = self.script.get(question, self.default or ([], ""))
        made = []
        for tool, arguments in calls:
            output = asyncio.run(self.kb._call_tool(tool, arguments))
            made.append(ToolCall(tool, arguments, output, output.lstrip().startswith("Error:")))
        return AgentRun(answer=answer, tool_calls=made)


def default_fake_agent(kb: KbClient) -> ScriptedAgent:
    """``--agent fake``: overview, one search for the question, read the top hit, answer with it."""

    class _Fake(ScriptedAgent):
        name = "fake"

        def run(self, question: str) -> AgentRun:
            made = []

            def call(tool, arguments):
                output = asyncio.run(self.kb._call_tool(tool, arguments))
                made.append(ToolCall(tool, arguments, output, output.lstrip().startswith("Error:")))
                return output

            call("getKnowledgeBaseOverview", {})
            hits = call("searchKnowledgeBase", search_arguments(question))
            found = [c for c in _cited(hits)]
            if not found:
                return AgentRun(answer="I could not find this in the knowledge base.", tool_calls=made)
            path, anchor = found[0]
            section = call("readKnowledgeBase", {"path": path, "anchor": anchor or "", "offset": 0, "limit": 200_000})
            excerpt = " ".join(section.split())[:400]
            return AgentRun(answer=f"{excerpt}\n\nSource: `{path}#{anchor}`" if anchor else excerpt, tool_calls=made)

    return _Fake(kb)


def search_arguments(query: str, **overrides) -> dict:
    """``searchKnowledgeBase`` arguments; kb-server's schema requires every parameter to be present."""
    arguments = {"query": query, "topK": 5, "category": "", "status": "", "type": "", "tag": ""}
    arguments.update(overrides)
    return arguments


def _cited(text: str):
    from agent_evals.kb import citations

    return citations(text)


class ClaudeAgent:
    """Claude via the Claude Agent SDK, connected to kb-server's streamable HTTP MCP endpoint."""

    name = "claude"

    def __init__(self, kb_url: str, model: str, max_budget_usd: float = 0.5, max_turns: int = 15) -> None:
        self.kb_url = kb_url.rstrip("/")
        self.model = model
        self.max_budget_usd = max_budget_usd
        self.max_turns = max_turns

    def run(self, question: str) -> AgentRun:
        return asyncio.run(self._run(question))

    async def _run(self, question: str) -> AgentRun:
        from claude_agent_sdk import (
            AssistantMessage,
            ClaudeAgentOptions,
            ResultMessage,
            ToolResultBlock,
            ToolUseBlock,
            UserMessage,
            query,
        )

        pending: dict[str, ToolUseBlock] = {}
        calls: list[ToolCall] = []
        answer, cost, error = "", None, None
        with tempfile.TemporaryDirectory(prefix="agent-evals-") as cwd:
            options = ClaudeAgentOptions(
                mcp_servers={MCP_SERVER_NAME: {"type": "http", "url": f"{self.kb_url}/mcp"}},
                tools=[],  # no built-in file, shell or web tools: the knowledge base is the only source
                allowed_tools=[f"mcp__{MCP_SERVER_NAME}"],
                setting_sources=[],  # no user or project settings, CLAUDE.md or hooks
                system_prompt=SYSTEM_PROMPT,
                model=self.model,
                max_turns=self.max_turns,
                max_budget_usd=self.max_budget_usd,
                cwd=cwd,
            )
            try:
                async for message in query(prompt=question, options=options):
                    if isinstance(message, AssistantMessage):
                        for block in message.content:
                            if isinstance(block, ToolUseBlock):
                                pending[block.id] = block
                    elif isinstance(message, UserMessage) and isinstance(message.content, list):
                        for block in message.content:
                            if isinstance(block, ToolResultBlock) and block.tool_use_id in pending:
                                use = pending.pop(block.tool_use_id)
                                calls.append(ToolCall(bare_tool_name(use.name), dict(use.input or {}),
                                                      _text(block.content), bool(block.is_error)))
                    elif isinstance(message, ResultMessage):
                        answer = message.result or ""
                        cost = message.total_cost_usd
                        if message.is_error:
                            error = f"agent stopped: {message.subtype}"
            except Exception as e:  # noqa: BLE001 — the SDK or its CLI failed: keep the calls made so far
                error = f"agent failed: {type(e).__name__}: {e}"
        for use in pending.values():  # a call without a result (budget or turn limit hit)
            calls.append(ToolCall(bare_tool_name(use.name), dict(use.input or {}), "", True))
        return AgentRun(answer=answer, tool_calls=calls, cost_usd=cost, error=error)


def _text(content) -> str:
    if content is None:
        return ""
    if isinstance(content, str):
        return content
    return "\n".join(part.get("text", "") if isinstance(part, dict) else str(part) for part in content)
