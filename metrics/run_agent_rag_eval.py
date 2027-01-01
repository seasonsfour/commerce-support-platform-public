"""Evaluate retrieval and citation metadata through the published RAG code path."""

from __future__ import annotations

import json
import os
import sys
from pathlib import Path
from typing import Any


ROOT = Path(__file__).resolve().parents[1]
SERVICE = ROOT / "agent-service"
DATASET = Path(__file__).with_name("agent_rag_eval_cases.json")
REPORT = Path(__file__).with_name("agent_rag_eval_report.json")

# This evaluation is deterministic and self-contained. It still calls the real
# retrieval/evidence-gate functions, but intentionally uses the shipped offline
# embedding and in-memory vector backend instead of an external API or Milvus.
os.environ["AGENT_OFFLINE_RAG"] = "1"
os.environ["AGENT_VECTOR_BACKEND"] = "memory"
os.environ["AGENT_OPENAI_API_KEY"] = ""
sys.path.insert(0, str(SERVICE))

from rag.documents import knowledge_documents  # noqa: E402
from rag.hybrid_retrieval import retrieve_knowledge  # noqa: E402
from rag.knowledge import promotion_policy_result  # noqa: E402


def main() -> int:
    dataset = json.loads(DATASET.read_text(encoding="utf-8"))
    docs = knowledge_documents()
    policy_sources: dict[str, dict[str, str]] = {}
    for doc in docs:
        metadata = doc.metadata
        policy_sources[metadata["policy_id"]] = {
            "source": metadata["source"],
            "title": metadata["title"],
        }

    supported_results: list[dict[str, Any]] = []
    reciprocal_ranks: list[float] = []
    hit_at_1 = 0
    hit_at_3 = 0
    citation_count = 0
    valid_citation_count = 0
    retrieval_coverage = 0
    mode = None
    embedding = None

    for case in dataset["supported_cases"]:
        result = retrieve_knowledge(case["query"], case["intent"], top_k=3)
        citations = result.citations
        policy_ids = [str((citation.metadata or {}).get("policy_id", "")) for citation in citations]
        expected = case["expected_policy_id"]
        rank = policy_ids.index(expected) + 1 if expected in policy_ids else None
        hit_at_1 += int(rank == 1)
        hit_at_3 += int(rank is not None and rank <= 3)
        reciprocal_ranks.append(1 / rank if rank is not None and rank <= 3 else 0.0)
        retrieval_coverage += int(bool(citations))
        valid_flags = []
        for citation in citations:
            citation_count += 1
            metadata = citation.metadata or {}
            expected_source = policy_sources.get(str(metadata.get("policy_id")))
            valid = bool(
                expected_source
                and citation.source == expected_source["source"]
                and citation.title == expected_source["title"]
                and citation.snippet.strip()
            )
            valid_citation_count += int(valid)
            valid_flags.append(valid)
        supported_results.append(
            {
                "id": case["id"],
                "expected_policy_id": expected,
                "retrieved_policy_ids": policy_ids,
                "expected_rank": rank,
                "hit_at_1": rank == 1,
                "hit_at_3": rank is not None and rank <= 3,
                "citation_provenance_valid": valid_flags,
            }
        )
        mode = mode or result.debug.get("mode")
        embedding = embedding or result.debug.get("embedding")

    unsupported_results: list[dict[str, Any]] = []
    abstained = 0
    for case in dataset["unsupported_cases"]:
        result = promotion_policy_result(f"eval-{case['id']}", case["query"])
        passed = not result.citations and result.next_action == "transfer_to_human"
        abstained += int(passed)
        unsupported_results.append(
            {
                "id": case["id"],
                "citation_count": len(result.citations),
                "next_action": result.next_action,
                "abstained_without_citation": passed,
            }
        )

    supported_total = len(supported_results)
    unsupported_total = len(unsupported_results)
    report = {
        "dataset": dataset["dataset_name"],
        "scope": "actual retrieval and promotion evidence-gate functions; offline local token embeddings + LangChain in-memory hybrid backend; not Milvus/online embedding or generated-answer faithfulness",
        "retrieval_mode": mode,
        "embedding_mode": embedding,
        "supported_queries": supported_total,
        "retrieval_coverage": round(retrieval_coverage / supported_total, 4) if supported_total else 0,
        "hit_at_1": round(hit_at_1 / supported_total, 4) if supported_total else 0,
        "hit_at_3": round(hit_at_3 / supported_total, 4) if supported_total else 0,
        "mrr_at_3": round(sum(reciprocal_ranks) / supported_total, 4) if supported_total else 0,
        "top1_citation_policy_match": round(hit_at_1 / supported_total, 4) if supported_total else 0,
        "citation_provenance_validity": round(valid_citation_count / citation_count, 4) if citation_count else 0,
        "citations_checked": citation_count,
        "valid_citations": valid_citation_count,
        "unsupported_queries": unsupported_total,
        "unsupported_abstentions": abstained,
        "unsupported_abstention_rate": round(abstained / unsupported_total, 4) if unsupported_total else 0,
        "supported_results": supported_results,
        "unsupported_results": unsupported_results,
    }
    REPORT.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0 if hit_at_3 == supported_total and valid_citation_count == citation_count and abstained == unsupported_total else 1


if __name__ == "__main__":
    raise SystemExit(main())
