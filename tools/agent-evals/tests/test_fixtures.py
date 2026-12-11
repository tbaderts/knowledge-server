"""The fixtures the other tests rely on work: a real kb-server and a fake judge model."""

import requests


def test_kb_server_serves_the_sample_repository(kb_server):
    health = requests.get(f"{kb_server}/api/kb/health", timeout=5).json()
    assert health["documentCount"] > 0
    repos = requests.get(f"{kb_server}/api/kb/repositories", timeout=5).json()
    assert "sample" in str(repos)


def test_fake_judge_answers_chat_completions(fake_judge):
    reply = requests.post(fake_judge.base_url, json={"model": "fake-judge", "messages": []}, timeout=5).json()
    assert "yes" in reply["choices"][0]["message"]["content"]
    assert len(fake_judge.requests) == 1
