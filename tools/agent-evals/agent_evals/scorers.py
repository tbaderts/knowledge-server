"""Deterministic scorers: checks on the trace and the answer that need no model.

- ``tool_protocol``: the agent searched, then read a document that search returned, before answering.
- ``citation_validity``: every ``repository/path#anchor`` the answer cites resolves on kb-server.
- ``expected_documents_read``: the agent read at least one of the case's expected documents.
- ``kb_tool_calls``: the number of knowledge-base tool calls, and whether it stays within budget.
"""

from __future__ import annotations

from mlflow.entities import Feedback, SpanType
from mlflow.genai.scorers import scorer

from agent_evals.dataset import DEFAULT_MAX_TOOL_CALLS
from agent_evals.kb import KbClient, citations, format_citation

SEARCH = "searchKnowledgeBase"
READ = "readKnowledgeBase"
KB_TOOLS = {"getKnowledgeBaseOverview", SEARCH, READ, "getRelatedKnowledge", "ping"}


def tool_spans(trace):
    """The trace's TOOL spans in the order they were called."""
    if trace is None:
        return []
    return sorted(trace.search_spans(span_type=SpanType.TOOL), key=lambda s: s.start_time_ns)


def _document(path: str | None) -> str:
    return (path or "").split("#", 1)[0].strip()


def _output(span) -> str:
    outputs = span.outputs or {}
    return outputs.get("result", "") if isinstance(outputs, dict) else str(outputs)


def _read_ok(span) -> bool:
    """A readKnowledgeBase call that returned the document or section (not an error)."""
    return span.name == READ and not (span.attributes or {}).get("is_error")


def documents_read(trace) -> list[str]:
    return [_document((s.inputs or {}).get("path")) for s in tool_spans(trace) if _read_ok(s)]


@scorer(name="tool_protocol")
def tool_protocol(trace) -> Feedback:
    spans = tool_spans(trace)
    if not any(s.name == SEARCH for s in spans):
        return Feedback(value=False, rationale="no searchKnowledgeBase call")
    if not any(_read_ok(s) for s in spans):
        return Feedback(value=False, rationale="no readKnowledgeBase call that returned a document")
    cited: set[str] = set()
    for span in spans:
        if span.name == SEARCH:
            cited.update(path for path, _ in citations(_output(span)))
        elif _read_ok(span) and _document((span.inputs or {}).get("path")) in cited:
            return Feedback(value=True, rationale=f"searched, then read {_document(span.inputs.get('path'))}, "
                                                  "a document the search returned")
    return Feedback(value=False, rationale="no readKnowledgeBase of a document returned by an earlier search")


def citation_validity_scorer(kb: KbClient):
    @scorer(name="citation_validity")
    def citation_validity(outputs) -> Feedback:
        found = citations(str(outputs or ""))
        if not found:
            return Feedback(value=False, rationale="no citations in the answer")
        unresolved = [format_citation(p, a) for p, a in found if not kb.resolves(p, a)]
        if unresolved:
            return Feedback(value=False, rationale=f"{len(found) - len(unresolved)} of {len(found)} citations resolve. "
                                                   f"Unresolved: {', '.join(unresolved)}")
        return Feedback(value=True, rationale=f"all {len(found)} citations resolve: "
                                              + ", ".join(format_citation(p, a) for p, a in found))

    return citation_validity


@scorer(name="expected_documents_read")
def expected_documents_read(trace, expectations) -> Feedback:
    expected = list((expectations or {}).get("expected_documents") or [])
    read = documents_read(trace)
    hit = [d for d in expected if d in read]
    if hit:
        return Feedback(value=True, rationale=f"read {', '.join(hit)}")
    return Feedback(value=False, rationale=f"read {', '.join(read) or 'nothing'}; expected one of {', '.join(expected)}")


@scorer(name="kb_tool_calls")
def kb_tool_calls(trace, expectations) -> list[Feedback]:
    count = sum(1 for s in tool_spans(trace) if s.name in KB_TOOLS)
    budget = int((expectations or {}).get("max_tool_calls") or DEFAULT_MAX_TOOL_CALLS)
    return [
        Feedback(name="kb_tool_calls", value=count, rationale=f"{count} knowledge-base tool calls"),
        Feedback(name="kb_tool_calls_within_budget", value=count <= budget,
                 rationale=f"{count} calls, budget {budget}"),
    ]


def deterministic_scorers(kb: KbClient) -> list:
    return [tool_protocol, citation_validity_scorer(kb), expected_documents_read, kb_tool_calls]
