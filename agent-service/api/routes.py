"""FastAPI 路由层，只负责接入 Agent、Resume、Trace、Eval 和 Feedback。"""

from __future__ import annotations

from app_runtime.app_logging import observe_operation

from typing import Any
import os

from fastapi import FastAPI, Depends
from api.access import Identity, authenticate, require_admin, authorize_session
from fastapi.middleware.cors import CORSMiddleware

from agents.customer_service_agent import CommerceSupportAgent
from api.schemas import *
from config.settings import CASES_PATH, load_agent_capabilities
from evals.runner import EvalRunner
from feedback.attribution import FailureAttributor, build_backfilled_case
from observability.trace import trace_store
from rag.hybrid_retrieval import get_knowledge_index, reset_hybrid_index_and_cache
from state.session_state import BACKFILLED_CASES, FEEDBACK_RECORDS

agent = CommerceSupportAgent()
eval_runner = EvalRunner(agent, CASES_PATH)
eval_runner.backfilled_cases = BACKFILLED_CASES
failure_attributor = FailureAttributor()
app = FastAPI(title="Commerce Support Agent API")
app.add_middleware(
    CORSMiddleware,
    allow_origins=[origin.strip() for origin in os.getenv(
        "AGENT_CORS_ORIGINS", "http://localhost:5173,http://127.0.0.1:5173"
    ).split(",") if origin.strip()],
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.get("/health")
def health() -> dict[str, str]:
    """Return the service health state."""
    return {"status": "ok", "service": "commerce-support-agent"}


@app.get("/capabilities")
def capabilities() -> dict[str, Any]:
    """返回当前应用能力清单。"""
    return load_agent_capabilities()


@app.post("/knowledge/reload")
@observe_operation("knowledge_reload")
def reload_knowledge(identity: Identity = Depends(require_admin)) -> dict[str, Any]:
    """同步本机知识文件到共享 Milvus 集合，并清理检索与公共 FAQ 缓存。"""
    reset_hybrid_index_and_cache()
    index, _ = get_knowledge_index()
    milvus = index.vector_store if hasattr(index.vector_store, "name") else None
    return {
        "status": "ok",
        "service": "commerce-support-agent",
        "index": {
            "version": index.version,
            "chunk_count": len(index.documents),
            "collection_name": milvus.name if milvus is not None else None,
            "sync_mode": index.sync_mode,
        },
    }


@app.post("/chat", response_model=ChatResponse)
def chat(request: ChatRequest, identity: Identity = Depends(authenticate)) -> ChatResponse:
    """Handle one customer-service chat request."""
    authorize_session(identity, request.session_id, request.runtime_user_id, create=True)
    return agent.chat(request)


@app.post("/chat/resume", response_model=ChatResumeResponse)
def chat_resume(request: ChatResumeRequest, identity: Identity = Depends(authenticate)) -> ChatResumeResponse:
    """恢复一个暂停在 HITL 节点的售后 workflow。"""
    owner = authorize_session(identity, request.session_id, request.runtime_user_id)
    # Gateway requests confirm the customer's application; they never grant an admin role.
    request = request.model_copy(update={
        "runtime_user_id": owner,
        "reviewer_id": identity.user_id if identity.role == "service" else "agent-administrator",
        "reviewer_role": "customer_confirmation" if identity.role == "service" else "after_sale_manager",
    })
    return agent.resume(request)


@app.get("/sessions/{session_id}/trace", response_model=list[TraceEvent])
def session_trace(session_id: str, identity: Identity = Depends(authenticate)) -> list[TraceEvent]:
    """返回指定会话的公开 Trace。"""
    authorize_session(identity, session_id)
    return trace_store.list(session_id)


@app.post("/eval/run", response_model=EvalRunResponse)
def run_eval(request: EvalRunRequest, identity: Identity = Depends(require_admin)) -> EvalRunResponse:
    """运行运行 Agent 回归评测。"""
    return eval_runner.run(case_id=request.case_id)


@app.post("/feedback/submit", response_model=FeedbackSubmitResponse)
@observe_operation("feedback")
def submit_feedback(request: FeedbackRequest, identity: Identity = Depends(require_admin)) -> FeedbackSubmitResponse:
    """提交反馈、生成归因并回填成临时回归 case。"""
    authorize_session(identity, request.session_id)
    eval_report = eval_runner.run(case_id=request.case_id) if request.case_id else None
    eval_result = eval_report.results[0] if eval_report and eval_report.results else None
    events = trace_store.list(request.session_id)
    attributions = failure_attributor.attribute(feedback=request, trace_events=events, eval_result=eval_result)
    base_case = next((case for case in eval_runner.load_cases() if case["case_id"] == request.case_id), None)
    backfilled_case = build_backfilled_case(request, attributions, base_case)
    BACKFILLED_CASES.append(backfilled_case)
    record = FeedbackRecord(
        feedback_id=f"fb-{len(FEEDBACK_RECORDS) + 1:03d}",
        session_id=request.session_id,
        case_id=request.case_id,
        rating=request.rating,
        user_comment=request.user_comment,
        trace_event_names=[event.event_type for event in events],
        eval_failure_categories=eval_result.failure_categories if eval_result else [],
        attributions=attributions,
        backfilled_case=backfilled_case,
    )
    FEEDBACK_RECORDS.append(record)
    return FeedbackSubmitResponse(record=record, eval_report=eval_report)
