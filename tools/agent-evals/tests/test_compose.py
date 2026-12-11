"""AC-7: the MLflow service is in docker-compose.yml only under the 'evals' profile."""

import shutil
import subprocess

import pytest

from conftest import REPO_ROOT


def services(*profile_args) -> set[str]:
    result = subprocess.run(["docker", "compose", *profile_args, "config", "--services"], cwd=REPO_ROOT,
                            capture_output=True, text=True, timeout=60)
    assert result.returncode == 0, result.stderr
    return set(result.stdout.split())


@pytest.mark.skipif(shutil.which("docker") is None, reason="docker is not on PATH")
def test_mlflow_service_only_in_evals_profile():
    default = services()
    assert {"kb-server", "kb-explorer"} <= default
    assert "mlflow" not in default
    assert "mlflow" in services("--profile", "evals")
