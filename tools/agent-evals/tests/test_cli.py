"""AC-6: preflight failures exit 2 with a message naming what is wrong, before any case runs."""

import os
import socket
import subprocess
import sys

from conftest import SAMPLE_DATASET, TOOL_DIR


def run_cli(*args, env_drop=(), env=None, tracking_db=None):
    environment = {k: v for k, v in os.environ.items() if k not in env_drop}
    environment.update(env or {})
    if tracking_db is not None:
        environment["MLFLOW_TRACKING_URI"] = f"sqlite:///{tracking_db.as_posix()}"
    return subprocess.run([sys.executable, "-m", "agent_evals.cli", *args], cwd=TOOL_DIR, env=environment,
                          capture_output=True, text=True, timeout=120)


def closed_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def test_unreachable_kb_server_exits_2_naming_url(tmp_path):
    url = f"http://127.0.0.1:{closed_port()}"
    db = tmp_path / "mlflow.db"
    result = run_cli("--kb-url", url, "--agent", "fake", "--dataset", str(SAMPLE_DATASET), tracking_db=db)
    assert result.returncode == 2, result.stderr
    assert f"kb-server is not reachable at {url}" in result.stderr
    assert not db.exists(), "no MLflow store may be touched before the preflight passes"


def test_missing_api_key_exits_2_naming_variable(kb_server, tmp_path):
    db = tmp_path / "mlflow.db"
    result = run_cli("--kb-url", kb_server, "--agent", "claude", "--dataset", str(SAMPLE_DATASET),
                     env_drop=("ANTHROPIC_API_KEY",), tracking_db=db)
    assert result.returncode == 2, result.stderr
    assert "ANTHROPIC_API_KEY" in result.stderr
    assert not db.exists()


def test_missing_judge_key_exits_2_naming_variable(kb_server, tmp_path):
    result = run_cli("--kb-url", kb_server, "--agent", "fake", "--judge-model", "openai:/gpt-judge",
                     "--dataset", str(SAMPLE_DATASET), env_drop=("OPENAI_API_KEY",), tracking_db=tmp_path / "m.db")
    assert result.returncode == 2, result.stderr
    assert "OPENAI_API_KEY" in result.stderr


def test_invalid_dataset_exits_2_naming_the_case(kb_server, tmp_path):
    dataset = tmp_path / "bad.yaml"
    dataset.write_text("cases:\n  - id: ghost\n    question: q\n    expected_documents: [sample/ghost.md]\n"
                       "    expected_facts: [f]\n", encoding="utf-8")
    result = run_cli("--kb-url", kb_server, "--agent", "fake", "--judge-model", "openai:/fake",
                     "--dataset", str(dataset), env={"OPENAI_API_KEY": "x"}, tracking_db=tmp_path / "m.db")
    assert result.returncode == 2, result.stderr
    assert "ghost" in result.stderr and "sample/ghost.md" in result.stderr


def test_limit_below_one_is_rejected(tmp_path):
    result = run_cli("--agent", "fake", "--limit", "0", tracking_db=tmp_path / "m.db")
    assert result.returncode == 2
    assert "--limit" in result.stderr
