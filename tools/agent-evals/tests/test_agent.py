"""ClaudeAgent turns Agent SDK messages into an AgentRun, without a model: query() is scripted."""

import claude_agent_sdk as sdk
import pytest

from agent_evals.agent import MCP_SERVER_NAME, ClaudeAgent


def result(text="Three days (`sample/concepts/reservations.md#holds`).", is_error=False, subtype="success"):
    return sdk.ResultMessage(subtype=subtype, duration_ms=1, duration_api_ms=1, is_error=is_error,
                             num_turns=2, session_id="s", result=text, total_cost_usd=0.012)


def scripted(monkeypatch, messages, raise_after=None):
    seen = {}

    async def fake_query(*, prompt, options):
        seen["prompt"], seen["options"] = prompt, options
        for message in messages:
            yield message
        if raise_after:
            raise raise_after

    monkeypatch.setattr(sdk, "query", fake_query)
    return seen


def search_use():
    return sdk.ToolUseBlock(id="t1", name=f"mcp__{MCP_SERVER_NAME}__searchKnowledgeBase", input={"query": "hold"})


def test_tool_uses_and_results_become_ordered_tool_calls(monkeypatch):
    seen = scripted(monkeypatch, [
        sdk.AssistantMessage(content=[sdk.TextBlock("Let me search."), search_use()], model="m"),
        sdk.UserMessage(content=[sdk.ToolResultBlock(tool_use_id="t1", content=[{"type": "text", "text": "hits"}])]),
        sdk.AssistantMessage(content=[sdk.ToolUseBlock(id="t2", name=f"mcp__{MCP_SERVER_NAME}__readKnowledgeBase",
                                                       input={"path": "sample/concepts/reservations.md"})], model="m"),
        sdk.UserMessage(content=[sdk.ToolResultBlock(tool_use_id="t2", content="Error: no section", is_error=True)]),
        result(),
    ])

    run = ClaudeAgent("http://kb:8091/", model="claude-test", max_budget_usd=0.25).run("How long is a hold kept?")

    assert [(c.name, c.output, c.is_error) for c in run.tool_calls] == [
        ("searchKnowledgeBase", "hits", False),
        ("readKnowledgeBase", "Error: no section", True),
    ]
    assert run.tool_calls[1].arguments == {"path": "sample/concepts/reservations.md"}
    assert run.answer.startswith("Three days") and run.cost_usd == 0.012 and run.error is None
    options = seen["options"]
    assert options.mcp_servers == {MCP_SERVER_NAME: {"type": "http", "url": "http://kb:8091/mcp"}}
    assert options.tools == [] and options.setting_sources == []
    assert options.allowed_tools == [f"mcp__{MCP_SERVER_NAME}"]
    assert (options.model, options.max_budget_usd) == ("claude-test", 0.25)
    assert seen["prompt"] == "How long is a hold kept?"


def test_error_result_and_call_without_result_are_kept(monkeypatch):
    scripted(monkeypatch, [
        sdk.AssistantMessage(content=[search_use()], model="m"),
        result(text="", is_error=True, subtype="error_max_budget_usd"),
    ])
    run = ClaudeAgent("http://kb:8091", model="m").run("q")
    assert run.error == "agent stopped: error_max_budget_usd"
    assert [(c.name, c.is_error) for c in run.tool_calls] == [("searchKnowledgeBase", True)]


def test_sdk_failure_keeps_the_calls_made_so_far(monkeypatch):
    scripted(monkeypatch, [
        sdk.AssistantMessage(content=[search_use()], model="m"),
        sdk.UserMessage(content=[sdk.ToolResultBlock(tool_use_id="t1", content="hits")]),
    ], raise_after=sdk.CLIConnectionError("CLI went away"))
    run = ClaudeAgent("http://kb:8091", model="m").run("q")
    assert [c.name for c in run.tool_calls] == ["searchKnowledgeBase"]
    assert "CLI went away" in run.error
    assert run.answer == ""


@pytest.mark.parametrize("name,expected", [("mcp__knowledge__ping", "ping"), ("Read", "Read")])
def test_non_knowledge_tools_keep_their_name(name, expected):
    from agent_evals.agent import bare_tool_name

    assert bare_tool_name(name) == expected
