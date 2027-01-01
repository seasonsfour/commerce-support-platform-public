# Commerce Support Agent

Python service that handles customer-service requests across commerce tools, policy retrieval, and approval workflows.

## Request flow

```text
customer storefront
       │ signed-in request
       ▼
Spring Boot customer-service gateway
       │ trusted user identity + limited runtime context
       ▼
FastAPI agent ── route and safety checks
       ├── commerce tools ──> Spring Boot business APIs
       ├── hybrid policy retrieval ──> Milvus
       ├── session memory / approval checkpoints ──> Redis
       └── model provider ──> OpenAI-compatible API
```

The Java service remains the source of truth for products, orders, and customer ownership. The agent receives a trusted user identity from the gateway, then reads current business facts through a service token. Refund and return requests stop at a human approval boundary; this service does not move money.

## Capabilities

- Structured intent and route planning with deterministic policy constraints
- Read-only product, order, logistics, and refund-status tools
- Hybrid vector and keyword retrieval with citations and optional reranking
- Refund and return workflows with checkpoints, resume tokens, and idempotency
- Redis-backed session memory and workflow state
- Prompt-injection handling and safe degradation when dependencies are unavailable
- Public trace, evaluation, feedback attribution, and request cost summaries

## Local execution

The repository root Docker Compose file runs this service alongside the Java backend, Redis, and Milvus. Configure the root `.env` file and run `docker compose up --build -d` from the repository root. The agent listens on `127.0.0.1:8000`; API docs are at `/docs` and OpenAPI JSON is at `/openapi.json`.

For direct development, create a Python 3.12 virtual environment, install `requirements.txt`, set the environment variables from the root `.env.example`, then run:

```bash
python main.py
```

Required runtime services for full behavior: the Java commerce API, Redis, Milvus, and an OpenAI-compatible API key for model and embedding calls. If the model key is empty, deterministic response paths remain available; semantic retrieval is limited.

## API

- `GET /health` — liveness
- `GET /capabilities` — feature manifest for the workbench
- `POST /chat` — customer-service request
- `POST /chat/resume` — continue a paused approval workflow
- `GET /sessions/{session_id}/trace` — sanitized trace events, with authenticated session access
- `POST /eval/run` — run the fixed agent evaluation set
- `POST /feedback/submit` — submit feedback against a trace or evaluation
- `POST /knowledge/reload` — synchronize knowledge files to Milvus

For the request/response contract, see the API docs while the service is running.

All endpoints above except `/health` require authentication; `/capabilities` is also public.
Commerce gateway requests use `Authorization: Bearer <AGENT_SERVICE_AUTH_TOKEN>` and a trusted `X-Agent-User-Id` header.
Workbench management uses a distinct `AGENT_ADMIN_AUTH_TOKEN`; evaluation, feedback and knowledge reload are admin-only.
Sessions are bound to their first authenticated owner in Redis. Authorization storage failures block requests with 503.
See [configuration and migration notes](../docs/OPTIMIZATION.md).
