"""Turn one agent run into an MLflow trace: an AGENT root span with one TOOL span per tool call.

The spans are built from the agent's ``ToolCall``s, so a scripted agent and Claude produce traces of
the same shape, and the scorers read exactly what a live run records.
"""

from __future__ import annotations

from collections.abc import Callable

import mlflow
from mlflow.entities import SpanType

from agent_evals.agent import Agent


def predict_fn(agent: Agent) -> Callable[[str], str]:
    """The ``predict_fn`` for ``mlflow.genai.evaluate``: answers one question and traces the run."""

    @mlflow.trace(name="agent", span_type=SpanType.AGENT)
    def answer(question: str) -> str:
        run = agent.run(question)
        root = mlflow.get_current_active_span()
        if root is not None:
            root.set_attributes({"agent": agent.name, "kb_tool_calls": len(run.tool_calls)})
            if run.cost_usd is not None:
                root.set_attribute("cost_usd", run.cost_usd)
            if run.error:
                root.set_attribute("agent_error", run.error)
        for call in run.tool_calls:
            with mlflow.start_span(name=call.name, span_type=SpanType.TOOL) as span:
                span.set_inputs(call.arguments)
                span.set_attributes({"tool_name": call.name, "is_error": call.is_error})
                span.set_outputs({"result": call.output})
        if run.error and not run.answer:
            raise RuntimeError(run.error)
        return run.answer

    return answer
