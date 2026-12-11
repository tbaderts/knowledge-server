"""agent-evals: run an agent against kb-server for every case of a dataset and score it in MLflow.

Exit codes: 0 the run was recorded (whatever the scores), 2 a preflight check failed (kb-server
unreachable, missing credentials, invalid dataset) and nothing ran, 1 an unexpected error.
"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

DEFAULT_DATASET = Path(__file__).resolve().parents[1] / "datasets" / "sample.yaml"
DEFAULT_AGENT_MODEL = "claude-sonnet-5-5"
PROVIDER_KEYS = {"anthropic": "ANTHROPIC_API_KEY", "openai": "OPENAI_API_KEY"}


class PreflightError(Exception):
    pass


def _positive_int(value: str) -> int:
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError(f"must be 1 or more, got {number}")
    return number


def parse_args(argv: list[str] | None) -> argparse.Namespace:
    from agent_evals.judges import DEFAULT_JUDGE_MODEL

    p = argparse.ArgumentParser(prog="agent-evals", description=__doc__.splitlines()[0])
    p.add_argument("--dataset", type=Path, default=DEFAULT_DATASET, help="agent eval dataset (YAML)")
    p.add_argument("--kb-url", default=os.environ.get("KB_URL", "http://localhost:8091"),
                   help="kb-server base URL; MCP is served at <url>/mcp (default: $KB_URL or http://localhost:8091)")
    p.add_argument("--agent", choices=["claude", "fake"], default="claude",
                   help="claude: Claude via the Agent SDK; fake: a scripted search-and-read agent, no model")
    p.add_argument("--agent-model", default=DEFAULT_AGENT_MODEL, help=f"Claude model (default {DEFAULT_AGENT_MODEL})")
    p.add_argument("--judge-model", default=os.environ.get("JUDGE_MODEL", DEFAULT_JUDGE_MODEL),
                   help=f"MLflow judge model URI (default: $JUDGE_MODEL or {DEFAULT_JUDGE_MODEL})")
    p.add_argument("--judge-base-url", default=os.environ.get("JUDGE_BASE_URL"),
                   help="route judge calls to this OpenAI-compatible endpoint")
    p.add_argument("--experiment", default="kb-agent-evals", help="MLflow experiment name")
    p.add_argument("--max-budget-usd", type=float, default=0.5, help="spending limit per case for the Claude agent")
    p.add_argument("--limit", type=_positive_int, help="evaluate only the first N cases")
    return p.parse_args(argv)


def preflight(args):
    """Check kb-server, credentials and the dataset; return the client and the cases."""
    from agent_evals.dataset import DatasetError, load_dataset
    from agent_evals.kb import KbClient, KbUnavailable

    kb = KbClient(args.kb_url)
    try:
        kb.health()
    except KbUnavailable as e:
        raise PreflightError(str(e)) from e

    if args.agent == "claude" and not os.environ.get("ANTHROPIC_API_KEY"):
        raise PreflightError("ANTHROPIC_API_KEY is not set; the claude agent needs it (or use --agent fake)")
    provider = args.judge_model.split(":/", 1)[0] if ":/" in args.judge_model else ""
    if (key := PROVIDER_KEYS.get(provider)) and not os.environ.get(key):
        raise PreflightError(f"{key} is not set; the judge model {args.judge_model} needs it")

    try:
        cases = load_dataset(args.dataset, kb.document_exists)
    except DatasetError as e:
        raise PreflightError(f"invalid dataset {args.dataset}: {e}") from e
    return kb, cases[: args.limit] if args.limit else cases


def run(args, kb, cases) -> str:
    import mlflow

    from agent_evals.agent import ClaudeAgent, default_fake_agent
    from agent_evals.dataset import to_eval_records
    from agent_evals.judges import build_judges
    from agent_evals.scorers import deterministic_scorers
    from agent_evals.tracing import predict_fn

    agent = (ClaudeAgent(args.kb_url, args.agent_model, args.max_budget_usd) if args.agent == "claude"
             else default_fake_agent(kb))
    mlflow.set_experiment(args.experiment)
    with mlflow.start_run(run_name=f"{agent.name}-{Path(args.dataset).stem}") as active:
        mlflow.log_params({
            "agent": agent.name,
            "agent_model": args.agent_model if args.agent == "claude" else "none",
            "judge_model": args.judge_model,
            "dataset": str(args.dataset),
            "cases": len(cases),
            "kb_url": args.kb_url,
        })
        result = mlflow.genai.evaluate(
            data=to_eval_records(cases),
            predict_fn=predict_fn(agent),
            scorers=deterministic_scorers(kb) + build_judges(args.judge_model, args.judge_base_url),
        )
        run_id = active.info.run_id

    print(f"agent-evals: run {run_id} in experiment '{args.experiment}' ({len(cases)} cases, "
          f"tracking {mlflow.get_tracking_uri()})")
    for name, value in sorted((result.metrics or {}).items()):
        print(f"  {name:45} {value:.3f}" if isinstance(value, float) else f"  {name:45} {value}")
    return run_id


def main(argv: list[str] | None = None) -> int:
    args = parse_args(argv)
    try:
        kb, cases = preflight(args)
    except PreflightError as e:
        print(f"agent-evals: {e}", file=sys.stderr)
        return 2
    try:
        run(args, kb, cases)
    except Exception as e:  # noqa: BLE001 — report and exit 1 rather than a traceback
        print(f"agent-evals: run failed: {type(e).__name__}: {e}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
