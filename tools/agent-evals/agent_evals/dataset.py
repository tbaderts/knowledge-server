"""The agent eval dataset: questions, the documents an agent should read, the facts an answer needs.

Format (YAML)::

    cases:
      - id: loan-states                     # unique, lower-case letters, digits and dashes
        question: "What states can a loan be in?"
        expected_documents: [sample/concepts/loan-lifecycle.md]
        expected_facts: ["A loan is ACTIVE, OVERDUE, RETURNED or LOST."]
        max_tool_calls: 8                   # optional budget of knowledge-base tool calls

Document paths are citations without an anchor: ``<repository>/<path within it>``.
"""

from __future__ import annotations

import re
from collections.abc import Callable
from dataclasses import dataclass
from pathlib import Path

import yaml

DEFAULT_MAX_TOOL_CALLS = 8
_ID = re.compile(r"^[a-z0-9][a-z0-9-]*$")


class DatasetError(ValueError):
    """The dataset file is unreadable or one of its cases is invalid."""


@dataclass(frozen=True)
class EvalCase:
    id: str
    question: str
    expected_documents: list[str]
    expected_facts: list[str]
    max_tool_calls: int = DEFAULT_MAX_TOOL_CALLS


def load_dataset(path: Path | str, document_exists: Callable[[str], bool]) -> list[EvalCase]:
    """Load and validate a dataset; ``document_exists`` checks each expected document path."""
    path = Path(path)
    try:
        data = yaml.safe_load(path.read_text(encoding="utf-8"))
    except (OSError, yaml.YAMLError) as e:
        raise DatasetError(f"cannot read dataset {path}: {e}") from e
    if not isinstance(data, dict) or not isinstance(data.get("cases"), list) or not data["cases"]:
        raise DatasetError(f"dataset {path} has no 'cases' list")

    cases: list[EvalCase] = []
    seen: set[str] = set()
    for index, raw in enumerate(data["cases"], start=1):
        if not isinstance(raw, dict):
            raise DatasetError(f"case #{index} is not a mapping")
        case_id = str(raw.get("id") or "").strip()
        if not _ID.match(case_id):
            raise DatasetError(f"case #{index}: 'id' must be lower-case letters, digits and dashes, got {case_id!r}")
        if case_id in seen:
            raise DatasetError(f"duplicate id '{case_id}'")
        seen.add(case_id)

        question = str(raw.get("question") or "").strip()
        if not question:
            raise DatasetError(f"case '{case_id}': 'question' is missing")
        documents = _string_list(raw.get("expected_documents"))
        if not documents:
            raise DatasetError(f"case '{case_id}': 'expected_documents' needs at least one document")
        facts = _string_list(raw.get("expected_facts"))
        if not facts:
            raise DatasetError(f"case '{case_id}': 'expected_facts' needs at least one fact")
        budget = raw.get("max_tool_calls", DEFAULT_MAX_TOOL_CALLS)
        if not isinstance(budget, int) or budget < 1:
            raise DatasetError(f"case '{case_id}': 'max_tool_calls' must be a positive integer")

        for document in documents:
            if "#" in document:
                raise DatasetError(f"case '{case_id}': expected document '{document}' must not have an anchor")
            if not document_exists(document):
                raise DatasetError(f"case '{case_id}': expected document '{document}' does not exist")

        cases.append(EvalCase(case_id, question, documents, facts, budget))
    return cases


def to_eval_records(cases: list[EvalCase]) -> list[dict]:
    """The records ``mlflow.genai.evaluate`` takes: ``inputs`` for the agent, ``expectations`` for scorers."""
    return [
        {
            "inputs": {"question": case.question},
            "expectations": {
                "expected_documents": case.expected_documents,
                "expected_facts": case.expected_facts,
                "max_tool_calls": case.max_tool_calls,
            },
            "tags": {"case_id": case.id},
        }
        for case in cases
    ]


def _string_list(value) -> list[str]:
    if isinstance(value, str):
        value = [value]
    if not isinstance(value, list):
        return []
    return [str(v).strip() for v in value if str(v).strip()]
