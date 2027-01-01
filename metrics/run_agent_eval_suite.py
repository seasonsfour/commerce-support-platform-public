"""Run the 70-case route and 30-case RAG suites and write a combined summary."""

from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path


METRICS = Path(__file__).resolve().parent
ROUTE_REPORT = METRICS / "agent_route_boundary_report.json"
RAG_REPORT = METRICS / "agent_rag_eval_report.json"
SUITE_REPORT = METRICS / "agent_eval_suite_report.json"


def run(script_name: str, env: dict[str, str]) -> subprocess.CompletedProcess[str]:
    return subprocess.run(
        [sys.executable, str(METRICS / script_name)],
        cwd=METRICS.parents[0] / "agent-service",
        env=env,
        capture_output=True,
        text=True,
        check=False,
    )


def main() -> int:
    env = os.environ.copy()
    env["AGENT_OFFLINE_RAG"] = "1"
    env["AGENT_VECTOR_BACKEND"] = "memory"
    env["AGENT_OPENAI_API_KEY"] = ""

    route_process = run("run_agent_route_boundary_eval.py", env)
    rag_process = run("run_agent_rag_eval.py", env)
    if not ROUTE_REPORT.exists() or not RAG_REPORT.exists():
        print("One or more evaluation reports were not produced.")
        if route_process.stderr:
            print(route_process.stderr)
        if rag_process.stderr:
            print(rag_process.stderr)
        return 2

    route = json.loads(ROUTE_REPORT.read_text(encoding="utf-8"))
    rag = json.loads(RAG_REPORT.read_text(encoding="utf-8"))
    rag_total = rag["supported_queries"] + rag["unsupported_queries"]
    report = {
        "suite": "commerce_agent_eval_suite_v1_100",
        "total_cases": route["total"] + rag_total,
        "route_cases": route["total"],
        "rag_cases": rag_total,
        "route_metrics": {
            "passed": route["passed"],
            "failed": route["failed"],
            "accuracy": route["intent_routing_accuracy"],
            "high_risk_cases": route["high_risk_cases"],
            "high_risk_recall": route["high_risk_request_recall"],
            "high_risk_precision": route["high_risk_request_precision"],
            "false_positive_high_risk_routes": route["false_positive_high_risk_routes"],
        },
        "rag_metrics": {
            "supported_queries": rag["supported_queries"],
            "hit_at_1": rag["hit_at_1"],
            "hit_at_3": rag["hit_at_3"],
            "mrr_at_3": rag["mrr_at_3"],
            "top1_citation_policy_match": rag["top1_citation_policy_match"],
            "citation_provenance_validity": rag["citation_provenance_validity"],
            "citations_checked": rag["citations_checked"],
            "unsupported_queries": rag["unsupported_queries"],
            "unsupported_abstentions": rag["unsupported_abstentions"],
            "unsupported_abstention_rate": rag["unsupported_abstention_rate"],
            "retrieval_mode": rag["retrieval_mode"],
            "embedding_mode": rag["embedding_mode"],
        },
        "scope": "100 samples total: 70 deterministic fallback intent-route cases and 30 RAG cases. RAG uses the actual retrieval/evidence-gate code with offline local token embeddings and the in-memory hybrid backend; it does not measure Milvus/online embeddings or generated-answer faithfulness. Route and RAG metrics are reported separately, not collapsed into one accuracy.",
        "reports": {
            "route": ROUTE_REPORT.name,
            "rag": RAG_REPORT.name,
        },
    }
    SUITE_REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))

    runner_error = route_process.returncode not in (0, 1) or rag_process.returncode != 0
    if runner_error:
        if route_process.stderr:
            print(route_process.stderr)
        if rag_process.stderr:
            print(rag_process.stderr)
        return 2
    # A non-zero result indicates route cases that need attention. Reports are
    # still written so failures remain measurable instead of being hidden.
    return 1 if route["failed"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
