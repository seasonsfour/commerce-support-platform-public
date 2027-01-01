# Commerce Agent evaluation suite

The suite contains **100 manually curated cases** split into two separate measurements:

- **70 route cases** exercise the deterministic fallback intent classifier in `agent-service/tools/planning.py`.
- **30 RAG cases** exercise the real retrieval and promotion evidence-gate functions against the published knowledge files: 26 answerable questions and 4 unpublished-promotion requests.

## Latest run

### Intent routing (70 cases)

- Accuracy: **65/70 (92.86%)**
- High-risk refund/return recall: **21/21 (100%)**
- High-risk precision: **21/23 (91.30%)**
- False positive high-risk routes: **2**

The report contains the five misclassified examples. They are retained as failures to expose route-boundary gaps instead of changing the expected labels to force a perfect score.

### Retrieval and citation metadata (30 cases)

- Supported-query Hit@1: **26/26 (100%)**
- Supported-query Hit@3: **26/26 (100%)**
- MRR@3: **1.00**
- Citation policy match at rank 1: **26/26 (100%)**; this is the same rank check as Hit@1, not an independent answer-quality metric.
- Citation provenance: **66/66 returned citations (100%)** had a known policy ID, matching source/title, and a non-empty snippet.
- Unsupported promotion requests abstained without citations and transferred to a human: **4/4 (100%)**.

The RAG evaluation runs the actual project retrieval/evidence-gate code, but forces `AGENT_OFFLINE_RAG=1` and the LangChain in-memory hybrid backend. It uses the project's deterministic local token embedding, not Milvus or a hosted semantic embedding model. Citation provenance checks source metadata integrity; it does not judge whether generated answer text is fully supported. The suite does not measure model-based routing, tool execution success, approval completion, production traffic, or end-to-end answer faithfulness.

## Reproduce

From the repository root, in an environment with `agent-service/requirements.txt` installed, run:

```powershell
python metrics/run_agent_eval_suite.py
```

The runner writes:

- `agent_route_boundary_report.json` — per-case intent results.
- `agent_rag_eval_report.json` — retrieval ranks, citation checks, and unsupported-query results.
- `agent_eval_suite_report.json` — combined 100-case summary with separate route and RAG metrics.

The command exits with code 1 while the route suite has known misclassifications; it still writes all reports so the failures can be inspected. Run the two lower-level scripts separately when debugging one measurement.
