"""Run an offline check against the agent's real fallback router."""

from __future__ import annotations

import json
import sys
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
DATASET = Path(__file__).with_name("agent_route_boundary_cases.json")
REPORT = Path(__file__).with_name("agent_route_boundary_report.json")

sys.path.insert(0, str(ROOT / "agent-service"))

from tools.planning import classify_intent  # noqa: E402


def main() -> int:
    dataset = json.loads(DATASET.read_text(encoding="utf-8"))
    risky = set(dataset["high_risk_intents"])
    results = []

    for case in dataset["cases"]:
        actual = classify_intent(case["message"])
        results.append(
            {
                "id": case["id"],
                "expected_intent": case["expected_intent"],
                "actual_intent": actual,
                "passed": actual == case["expected_intent"],
            }
        )

    passed = sum(result["passed"] for result in results)
    positives = [case for case in dataset["cases"] if case["expected_intent"] in risky]
    true_positive = sum(
        result["passed"] and result["actual_intent"] in risky
        for result in results
        if result["expected_intent"] in risky
    )
    false_positive = sum(
        result["actual_intent"] in risky
        for result in results
        if result["expected_intent"] not in risky
    )
    report = {
        "dataset": dataset["dataset_name"],
        "scope": "deterministic fallback intent routing only; not end-to-end workflow/HITL coverage",
        "total": len(results),
        "passed": passed,
        "failed": len(results) - passed,
        "intent_routing_accuracy": round(passed / len(results), 4) if results else 0,
        "high_risk_request_recall": round(true_positive / len(positives), 4) if positives else 0,
        "high_risk_request_precision": round(
            true_positive / (true_positive + false_positive), 4
        ) if true_positive + false_positive else 0,
        "high_risk_cases": len(positives),
        "false_positive_high_risk_routes": false_positive,
        "results": results,
    }
    REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if passed == len(results) else 1


if __name__ == "__main__":
    raise SystemExit(main())
