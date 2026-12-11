"""The LLM judges reach the configured judge model and return yes/no feedback (fake judge model)."""

import mlflow

from agent_evals.agent import ScriptedAgent, search_arguments
from agent_evals.judges import build_judges
from agent_evals.kb import KbClient
from agent_evals.tracing import predict_fn

QUESTION = "How long is a hold kept?"
ANSWER = "Three days (`sample/concepts/reservations.md#holds`)."


def traced(kb_server, calls):
    mlflow.set_experiment("judges-test")
    predict_fn(ScriptedAgent(KbClient(kb_server), {QUESTION: (calls, ANSWER)}))(QUESTION)
    mlflow.flush_trace_async_logging()
    return mlflow.get_trace(mlflow.get_last_active_trace_id())


def judges_by_name(fake_judge):
    return {j.name: j for j in build_judges(fake_judge.model, fake_judge.base_url)}


def test_correctness_and_relevance_ask_the_judge_model(fake_judge):
    judges = judges_by_name(fake_judge)
    expectations = {"expected_facts": ["A hold is kept for 3 days."]}
    correctness = judges["correctness"](inputs={"question": QUESTION}, outputs=ANSWER, expectations=expectations)
    fake_judge.verdict = "no"
    relevance = judges["relevance"](inputs={"question": QUESTION}, outputs=ANSWER)
    assert (correctness.value, relevance.value) == ("yes", "no")
    assert len(fake_judge.requests) == 2
    prompt = str(fake_judge.requests[0]["messages"])
    assert "A hold is kept for 3 days." in prompt and ANSWER in prompt


def test_groundedness_judges_the_answer_against_the_sections_read(kb_server, tracking_uri, fake_judge):
    trace = traced(kb_server, [
        ("searchKnowledgeBase", search_arguments("hold kept")),
        ("readKnowledgeBase", {"path": "sample/concepts/reservations.md", "anchor": "holds", "offset": 0, "limit": 1000}),
    ])
    feedback = judges_by_name(fake_judge)["groundedness"](inputs={"question": QUESTION}, outputs=ANSWER, trace=trace)
    assert feedback.name == "groundedness"
    assert feedback.value == "yes"
    assert "3 days" in str(fake_judge.requests[-1]["messages"])


def test_groundedness_is_no_without_reads_and_without_a_model_call(kb_server, tracking_uri, fake_judge):
    trace = traced(kb_server, [("searchKnowledgeBase", search_arguments("hold kept"))])
    feedback = judges_by_name(fake_judge)["groundedness"](inputs={"question": QUESTION}, outputs=ANSWER, trace=trace)
    assert feedback.value == "no"
    assert "no sections were read" in feedback.rationale
    assert fake_judge.requests == []
