"""LLM judges: correctness against the expected facts, relevance, groundedness in the sections read.

All three answer ``"yes"`` or ``"no"`` with a rationale. The judge model is an MLflow model URI such
as ``anthropic:/claude-sonnet-5-5`` or ``openai:/<model>``; ``base_url`` routes the calls elsewhere
(an OpenAI-compatible gateway, or the tests' fake judge).
"""

from __future__ import annotations

from typing import Literal

from mlflow.entities import Feedback
from mlflow.genai.judges import make_judge
from mlflow.genai.scorers import scorer

from agent_evals.scorers import READ, _output, tool_spans

DEFAULT_JUDGE_MODEL = "anthropic:/claude-sonnet-5-5"

CORRECTNESS = """\
You grade an answer to a question about a knowledge base.
Question: {{ inputs }}
Answer: {{ outputs }}
Expected facts: {{ expectations }}
Answer "yes" if the answer states every expected fact (in any wording) and contradicts none of
them; otherwise answer "no". Ignore citations, style and extra correct detail."""

RELEVANCE = """\
Question: {{ inputs }}
Answer: {{ outputs }}
Answer "yes" if the answer directly addresses the question that was asked, "no" if it answers a
different question, evades it or only describes how it searched."""

GROUNDEDNESS = """\
The inputs hold a question and the knowledge base sections an agent read before answering.
Inputs: {{ inputs }}
Answer: {{ outputs }}
Answer "yes" if every factual claim in the answer is supported by the sections, "no" if any claim
is missing from them or contradicts them."""


def build_judges(model: str = DEFAULT_JUDGE_MODEL, base_url: str | None = None) -> list:
    def judge(name: str, instructions: str):
        judge = make_judge(name=name, instructions=instructions, model=model, base_url=base_url,
                           feedback_value_type=Literal["yes", "no"])
        # make_judge gives categorical judges no aggregation; "yes"/"no" average to a pass rate
        judge.aggregations = ["mean"]
        return judge

    grounded = judge("groundedness", GROUNDEDNESS)

    @scorer(name="groundedness")
    def groundedness(inputs, outputs, trace) -> Feedback:
        sections = [_output(s) for s in tool_spans(trace) if s.name == READ and not s.attributes.get("is_error")]
        if not sections:
            return Feedback(value="no", rationale="no sections were read, so nothing grounds the answer")
        question = (inputs or {}).get("question", "")
        feedback = grounded(inputs={"question": question, "sections": sections}, outputs=outputs)
        feedback.name = "groundedness"
        return feedback

    return [judge("correctness", CORRECTNESS), judge("relevance", RELEVANCE), groundedness]
