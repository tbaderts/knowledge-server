"""AC-1: the agent eval dataset is valid against its repository, and a bad case is named."""

import pytest

from agent_evals.dataset import DatasetError, load_dataset, to_eval_records
from conftest import SAMPLE_DATASET, SAMPLE_DIR


def sample_document_exists(path: str) -> bool:
    """A document path ``sample/<path>`` exists in examples/sample-knowledge."""
    repository, _, rest = path.partition("/")
    return repository == "sample" and (SAMPLE_DIR / rest).is_file()


def write(tmp_path, text):
    file = tmp_path / "dataset.yaml"
    file.write_text(text, encoding="utf-8")
    return file


def test_sample_dataset_is_valid_against_the_sample_repository():
    cases = load_dataset(SAMPLE_DATASET, sample_document_exists)
    assert len(cases) >= 5
    assert len({c.id for c in cases}) == len(cases)
    for case in cases:
        assert case.question.strip()
        assert case.expected_documents
        assert all(sample_document_exists(d) for d in case.expected_documents)
        assert case.expected_facts


def test_unknown_expected_document_names_case_and_document(tmp_path):
    file = write(tmp_path, """
cases:
  - id: ghost
    question: "Where is the ghost?"
    expected_documents: [sample/concepts/ghost.md]
    expected_facts: ["There is none."]
""")
    with pytest.raises(DatasetError) as error:
        load_dataset(file, sample_document_exists)
    assert "ghost" in str(error.value)
    assert "sample/concepts/ghost.md" in str(error.value)


def test_case_without_expected_documents_is_rejected(tmp_path):
    file = write(tmp_path, """
cases:
  - id: no-docs
    question: "Anything?"
    expected_facts: ["x"]
""")
    with pytest.raises(DatasetError, match="no-docs.*expected_documents"):
        load_dataset(file, sample_document_exists)


def test_duplicate_ids_and_missing_question_are_rejected(tmp_path):
    dup = write(tmp_path, """
cases:
  - {id: a, question: q, expected_documents: [sample/concepts/catalogue.md], expected_facts: [f]}
  - {id: a, question: q, expected_documents: [sample/concepts/catalogue.md], expected_facts: [f]}
""")
    with pytest.raises(DatasetError, match="duplicate id 'a'"):
        load_dataset(dup, sample_document_exists)
    no_question = write(tmp_path, """
cases:
  - {id: b, expected_documents: [sample/concepts/catalogue.md], expected_facts: [f]}
""")
    with pytest.raises(DatasetError, match="b.*question"):
        load_dataset(no_question, sample_document_exists)


def test_records_carry_question_and_expectations():
    cases = load_dataset(SAMPLE_DATASET, sample_document_exists)
    record = to_eval_records(cases[:1])[0]
    assert record["inputs"] == {"question": cases[0].question}
    assert record["expectations"]["expected_documents"] == cases[0].expected_documents
    assert record["expectations"]["expected_facts"] == cases[0].expected_facts
    assert record["expectations"]["max_tool_calls"] == cases[0].max_tool_calls
