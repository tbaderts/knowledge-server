"""AC-2, AC-3, AC-4: the deterministic scorers, on traces recorded from scripted agent runs."""

import itertools

import mlflow
import pytest

from agent_evals.agent import ScriptedAgent, search_arguments
from agent_evals.kb import KbClient
from agent_evals.scorers import (
    citation_validity_scorer,
    expected_documents_read,
    kb_tool_calls,
    tool_protocol,
)
from agent_evals.tracing import predict_fn

LIFECYCLE = "sample/concepts/loan-lifecycle.md"
_ids = itertools.count()


def read(path, anchor=""):
    return ("readKnowledgeBase", {"path": path, "anchor": anchor, "offset": 0, "limit": 200_000})


def search(query):
    return ("searchKnowledgeBase", search_arguments(query))


@pytest.fixture
def trace_of(kb_server, tracking_uri):
    """Run a scripted agent with the given calls and return the recorded trace."""
    mlflow.set_experiment("scorers-test")

    def run(*calls, answer="answer"):
        question = f"question {next(_ids)}"
        agent = ScriptedAgent(KbClient(kb_server), {question: (list(calls), answer)})
        predict_fn(agent)(question)
        mlflow.flush_trace_async_logging()
        return mlflow.get_trace(mlflow.get_last_active_trace_id())

    return run


# AC-2 — tool_protocol

def test_tool_protocol_passes_search_then_read_of_cited_document(trace_of):
    trace = trace_of(search("what states can a loan be in"), read(LIFECYCLE, "states"))
    feedback = tool_protocol(trace=trace)
    assert feedback.value is True, feedback.rationale


def test_tool_protocol_fails_without_read(trace_of):
    feedback = tool_protocol(trace=trace_of(search("what states can a loan be in")))
    assert feedback.value is False
    assert "no readKnowledgeBase call" in feedback.rationale


def test_tool_protocol_fails_without_search(trace_of):
    feedback = tool_protocol(trace=trace_of(read(LIFECYCLE, "states")))
    assert feedback.value is False
    assert "no searchKnowledgeBase call" in feedback.rationale


def test_tool_protocol_fails_when_read_document_was_not_in_search_results(trace_of):
    trace = trace_of(search("how long is a hold kept"), read("sample/decisions/ADR-002-catalogue-search-engine.md"))
    feedback = tool_protocol(trace=trace)
    assert feedback.value is False
    assert "returned by an earlier search" in feedback.rationale


def test_tool_protocol_fails_when_read_comes_before_the_search(trace_of):
    trace = trace_of(read(LIFECYCLE, "states"), search("what states can a loan be in"))
    assert tool_protocol(trace=trace).value is False


# AC-3 — citation_validity (real kb-server)

def test_citation_validity_passes_for_resolvable_citations(kb_server):
    scorer = citation_validity_scorer(KbClient(kb_server))
    answer = (f"Loans are ACTIVE, OVERDUE, RETURNED or LOST (`{LIFECYCLE}#states`); "
              "see also sample/concepts/late-fees.md.")
    feedback = scorer(outputs=answer)
    assert feedback.value is True, feedback.rationale


def test_citation_validity_lists_unresolved_citations(kb_server):
    scorer = citation_validity_scorer(KbClient(kb_server))
    answer = (f"See `{LIFECYCLE}#states`, `{LIFECYCLE}#no-such-section` "
              "and `sample/concepts/ghost.md`.")
    feedback = scorer(outputs=answer)
    assert feedback.value is False
    assert f"{LIFECYCLE}#no-such-section" in feedback.rationale
    assert "sample/concepts/ghost.md" in feedback.rationale
    assert f"{LIFECYCLE}#states" not in feedback.rationale.split("Unresolved")[-1]


def test_relative_markdown_links_are_not_citations():
    from agent_evals.kb import citations

    text = "A [tier](../concepts/membership.md) limit; see `sample/concepts/late-fees.md#blocking`."
    assert citations(text) == [("sample/concepts/late-fees.md", "blocking")]


def test_citation_validity_fails_without_citations(kb_server):
    feedback = citation_validity_scorer(KbClient(kb_server))(outputs="Three days.")
    assert feedback.value is False
    assert "no citations" in feedback.rationale


# AC-4 — expected_documents_read and kb_tool_calls

def test_expected_documents_read(trace_of):
    trace = trace_of(search("loan states"), read(LIFECYCLE, "states"))
    assert expected_documents_read(trace=trace, expectations={"expected_documents": [LIFECYCLE]}).value is True
    other = {"expected_documents": ["sample/concepts/late-fees.md"]}
    missed = expected_documents_read(trace=trace, expectations=other)
    assert missed.value is False
    assert "sample/concepts/late-fees.md" in missed.rationale


def test_kb_tool_calls_counts_and_budget(trace_of):
    trace = trace_of(("getKnowledgeBaseOverview", {}), search("loan states"), read(LIFECYCLE, "states"))
    count, within = kb_tool_calls(trace=trace, expectations={"max_tool_calls": 3})
    assert (count.name, count.value) == ("kb_tool_calls", 3)
    assert (within.name, within.value) == ("kb_tool_calls_within_budget", True)
    _, over = kb_tool_calls(trace=trace, expectations={"max_tool_calls": 2})
    assert over.value is False
    assert "3" in over.rationale and "2" in over.rationale


def test_failed_reads_do_not_count(trace_of):
    trace = trace_of(search("what states can a loan be in"), read(LIFECYCLE, "no-such-section"))
    protocol = tool_protocol(trace=trace)
    assert protocol.value is False
    assert "no readKnowledgeBase" in protocol.rationale
    assert expected_documents_read(trace=trace, expectations={"expected_documents": [LIFECYCLE]}).value is False
