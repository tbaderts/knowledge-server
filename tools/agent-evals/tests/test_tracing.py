"""An agent run becomes one AGENT span with one TOOL span per tool call, in call order."""

import mlflow
from mlflow.entities import SpanType

from agent_evals.agent import ScriptedAgent, bare_tool_name, search_arguments
from agent_evals.kb import KbClient
from agent_evals.tracing import predict_fn

QUESTION = "How long is a hold kept?"


def test_run_is_traced_as_agent_with_ordered_tool_spans(kb_server, tracking_uri):
    agent = ScriptedAgent(KbClient(kb_server), {
        QUESTION: ([
            ("searchKnowledgeBase", search_arguments("hold kept")),
            ("readKnowledgeBase", {"path": "sample/concepts/reservations.md", "anchor": "holds", "offset": 0, "limit": 1000}),
        ], "Three days (`sample/concepts/reservations.md#holds`)."),
    })
    mlflow.set_experiment("tracing-test")

    answer = predict_fn(agent)(QUESTION)

    assert "Three days" in answer
    mlflow.flush_trace_async_logging()
    trace = mlflow.get_trace(mlflow.get_last_active_trace_id())
    root = trace.data.spans[0]
    assert root.span_type == SpanType.AGENT
    assert root.attributes["kb_tool_calls"] == 2
    tools = sorted(trace.search_spans(span_type=SpanType.TOOL), key=lambda s: s.start_time_ns)
    assert [s.name for s in tools] == ["searchKnowledgeBase", "readKnowledgeBase"]
    assert tools[1].inputs["path"] == "sample/concepts/reservations.md"
    assert "3 days" in tools[1].outputs["result"]
    assert tools[1].attributes["is_error"] is False


def test_bare_tool_name_strips_the_mcp_prefix():
    assert bare_tool_name("mcp__knowledge__searchKnowledgeBase") == "searchKnowledgeBase"
    assert bare_tool_name("readKnowledgeBase") == "readKnowledgeBase"
