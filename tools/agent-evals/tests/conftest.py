"""Shared fixtures: a real kb-server on the sample repository, a fake judge model, an MLflow store.

The kb-server fixture starts the built jar (``cd kb-server && ./gradlew bootJar``) on a free port,
serving ``examples/sample-knowledge`` as repository ``sample`` with embeddings off (BM25 only, no
Ollama). Set ``KB_URL`` to use a kb-server that is already running instead; it must serve the
sample repository under the name ``sample``.
"""

from __future__ import annotations

import json
import os
import socket
import subprocess
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import pytest
import requests

TOOL_DIR = Path(__file__).resolve().parents[1]
REPO_ROOT = TOOL_DIR.parents[1]
SAMPLE_DIR = REPO_ROOT / "examples" / "sample-knowledge"
SAMPLE_DATASET = TOOL_DIR / "datasets" / "sample.yaml"


def _free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


def _wait_healthy(url: str, proc: subprocess.Popen | None, timeout_s: float = 120) -> None:
    deadline = time.monotonic() + timeout_s
    while time.monotonic() < deadline:
        if proc is not None and proc.poll() is not None:
            raise RuntimeError(f"kb-server exited early with code {proc.returncode}")
        try:
            if requests.get(f"{url}/api/kb/health", timeout=2).ok:
                return
        except requests.RequestException:
            pass
        time.sleep(0.5)
    raise RuntimeError(f"kb-server did not become healthy at {url} within {timeout_s}s")


@pytest.fixture(scope="session")
def kb_server(tmp_path_factory) -> str:
    """Base URL of a kb-server serving the sample repository as ``sample``."""
    if url := os.environ.get("KB_URL"):
        _wait_healthy(url.rstrip("/"), None, timeout_s=10)
        yield url.rstrip("/")
        return

    jars = sorted((REPO_ROOT / "kb-server" / "build" / "libs").glob("kb-server-*-SNAPSHOT.jar"))
    jars = [j for j in jars if not j.name.endswith("-plain.jar")]
    if not jars:
        pytest.fail("kb-server jar not found: run ./gradlew bootJar in kb-server first")

    port = _free_port()
    work = tmp_path_factory.mktemp("kb-server")
    log = (work / "kb-server.log").open("w", encoding="utf-8")
    proc = subprocess.Popen(
        [
            "java", "-jar", str(jars[-1]),
            "--spring.profiles.active=dev",
            f"--server.port={port}",
            "--knowledge.repositories[0].name=sample",
            f"--knowledge.repositories[0].path={SAMPLE_DIR}",
            "--knowledge.index.embeddings.enabled=false",
            f"--knowledge.index.cache-dir={work / 'index'}",
            "--management.tracing.export.otlp.enabled=false",
        ],
        cwd=work,
        stdout=log,
        stderr=subprocess.STDOUT,
    )
    url = f"http://127.0.0.1:{port}"
    try:
        _wait_healthy(url, proc)
        yield url
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=20)
        except subprocess.TimeoutExpired:
            proc.kill()
        log.close()


class FakeJudge:
    """An OpenAI-compatible chat-completions endpoint that answers every judge with ``verdict``."""

    def __init__(self) -> None:
        self.verdict = "yes"
        self.requests: list[dict] = []
        judge = self

        class Handler(BaseHTTPRequestHandler):
            def do_POST(self):  # noqa: N802 (http.server naming)
                body = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
                judge.requests.append(body)
                content = json.dumps({"result": judge.verdict, "rationale": "fake judge"})
                payload = json.dumps({
                    "id": "fake", "object": "chat.completion", "created": 0,
                    "model": body.get("model"),
                    "choices": [{"index": 0, "finish_reason": "stop",
                                 "message": {"role": "assistant", "content": content}}],
                    "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2},
                }).encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)

            def log_message(self, *args):
                pass

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.base_url = f"http://127.0.0.1:{self._server.server_port}/v1/chat/completions"
        self.model = "openai:/fake-judge"
        threading.Thread(target=self._server.serve_forever, daemon=True).start()

    def close(self) -> None:
        self._server.shutdown()


@pytest.fixture(scope="session")
def fake_judge():
    """The fake judge; MLflow's openai provider wants a key, so a dummy one replaces any real key."""
    saved = os.environ.get("OPENAI_API_KEY")
    os.environ["OPENAI_API_KEY"] = "fake-judge-key"
    judge = FakeJudge()
    yield judge
    judge.close()
    if saved is None:
        os.environ.pop("OPENAI_API_KEY", None)
    else:
        os.environ["OPENAI_API_KEY"] = saved


@pytest.fixture(autouse=True)
def _fake_judge_reset(request):
    if "fake_judge" in request.fixturenames:
        judge = request.getfixturevalue("fake_judge")
        judge.verdict = "yes"
        judge.requests.clear()


@pytest.fixture(scope="session")
def _tracking_store(tmp_path_factory) -> str:
    return f"sqlite:///{(tmp_path_factory.mktemp('mlflow') / 'mlflow.db').as_posix()}"


@pytest.fixture
def tracking_uri(_tracking_store, monkeypatch) -> str:
    """A local MLflow store shared by the session (creating one takes seconds); tests use their own experiments."""
    import mlflow

    monkeypatch.setenv("MLFLOW_TRACKING_URI", _tracking_store)
    mlflow.set_tracking_uri(_tracking_store)
    return _tracking_store
