"""AC-5: a run over the sample dataset records one trace per case with every scorer's assessment."""

import mlflow

from agent_evals.cli import main
from agent_evals.dataset import load_dataset
from agent_evals.kb import KbClient
from conftest import SAMPLE_DATASET

DETERMINISTIC = {"tool_protocol", "citation_validity", "expected_documents_read",
                 "kb_tool_calls", "kb_tool_calls_within_budget"}
JUDGES = {"correctness", "relevance", "groundedness"}


def test_evaluation_run_records_traces_and_all_assessments(kb_server, fake_judge, tracking_uri, capsys):
    cases = load_dataset(SAMPLE_DATASET, KbClient(kb_server).document_exists)

    code = main(["--kb-url", kb_server, "--agent", "fake", "--dataset", str(SAMPLE_DATASET),
                 "--judge-model", fake_judge.model, "--judge-base-url", fake_judge.base_url,
                 "--experiment", "harness-test"])

    out = capsys.readouterr().out
    assert code == 0, out
    experiment = mlflow.get_experiment_by_name("harness-test")
    runs = mlflow.search_runs([experiment.experiment_id], output_format="list")
    assert len(runs) == 1
    run = runs[0]
    assert run.info.run_id in out
    assert run.data.params["agent"] == "fake"

    traces = mlflow.search_traces(run_id=run.info.run_id, return_type="list")
    assert len(traces) == len(cases)
    for trace in traces:
        assessments = {a.name: a for a in trace.info.assessments if a.name in DETERMINISTIC | JUDGES}
        assert set(assessments) == DETERMINISTIC | JUDGES, trace.info.trace_id
        errors = {name: a.feedback.error for name, a in assessments.items() if a.feedback.error}
        assert not errors, errors
    for name in DETERMINISTIC | JUDGES:
        assert f"{name}/mean" in run.data.metrics, sorted(run.data.metrics)
