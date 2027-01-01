# Commerce Support Platform

> 本仓库为个人项目的公开快照。商城使用模拟订单和测试账号，退款只演示审批流程。默认关闭短信发送。请使用本地测试配置，勿接入真实用户数据或生产服务。

An e-commerce support platform with a Java business backend, customer storefront, admin console, and a Python customer-service agent. It demonstrates commerce workflows and the service boundary between the agent and the commerce system.

## 本地快速启动

安装并启动 Docker Desktop。第一次运行时，在项目根目录用 PowerShell 复制配置模板。已有 `.env` 时会保留原配置。

```powershell
if (!(Test-Path .env)) { Copy-Item .env.example .env }
```

编辑 `.env`，为 `MYSQL_ROOT_PASSWORD`、`DEMO_USER_PASSWORD`、`DEMO_ADMIN_PASSWORD` 设置不同的密码。用长随机字符串替换 `AGENT_SERVICE_AUTH_TOKEN`。使用客服工作台的管理功能时，另设不同的 `AGENT_ADMIN_AUTH_TOKEN`。默认关闭短信发送，模型密钥可以留空。

```powershell
docker compose up --build -d
docker compose ps
```

首次构建需要下载依赖。服务就绪后，打开[商城](http://localhost:8081/)或[管理后台](http://localhost:8081/admin)，使用演示账号 `zhangsan` 或 `admin` 和上面设置的对应密码登录。可分别查看[商城健康检查](http://localhost:8081/actuator/health)和[客服健康检查](http://localhost:8000/health)。使用 `docker compose down` 停止服务并保留数据卷。

可选的[客服工作台](http://localhost:5173/)需要 Node.js 22.12+ 和 npm。在项目根目录另开终端，依次运行 `cd frontend`、`npm ci` 和 `npm run dev`。

## What it includes

- Spring Boot 3, Java 17, Spring Security, Spring Data JPA, MySQL
- Product catalog, cart, checkout, orders, payment simulation, logistics, promotions, and customer profiles
- Refund and after-sale requests, review workflows, account balance ledger, and administrative APIs
- A session-authenticated customer-service gateway that builds trusted order context from the signed-in user and calls the agent service
- Python agent orchestration with business tools, hybrid RAG, policy checks, HITL workflows, resume/idempotency, session memory, traces, evaluation, and cost summaries
- React + TypeScript agent workbench for chat, traces, scenario prompts, feedback, and evaluation views
- Separate customer storefront and administrator console
- OpenAPI documentation and Docker Compose development environment

## Architecture

```text
Storefront / Admin ──> Spring Boot API ──> MySQL
                              │
                              └──> Agent API ──> Redis / Milvus / Model API
                                       │
                                       └── trusted reads ──> Spring Boot API
React workbench ─────────────────────────> Agent API
```

The Java service owns commerce facts and authorization. It derives user identity from the login session, validates ownership of orders and after-sale records, then sends a limited context summary to the Python agent. The agent uses an authenticated service identity to read current commerce facts and applies policy checks before preparing high-risk actions.

## Run locally

Requirements: Docker Desktop. Docker builds the Java 17 backend, React storefront/admin, and Python 3.12 agent containers. The default local setup uses in-memory vector retrieval and does not require downloading Milvus or MinIO images.

1. Copy `.env.example` to `.env`, set unique passwords and a long random `AGENT_SERVICE_AUTH_TOKEN`. Set a separate `AGENT_ADMIN_AUTH_TOKEN` to enable the agent workbench's protected features, and enter it in the workbench credential field after opening the page.
2. Start the application stack:

   ```bash
   docker compose up --build -d
   ```

3. Start the agent workbench in another terminal:

   ```bash
   cd frontend
   npm ci
   npm run dev
   ```

The storefront is at `http://localhost:8081`; the admin console is at `/admin`. Java API docs are at `/doc.html`. The agent health endpoint is `http://localhost:8000/health` and its API docs are at `/docs`. The React agent workbench runs separately with `cd frontend && npm ci && npm run dev` (port 5173).

Set `AGENT_OPENAI_API_KEY` in `.env` to enable hosted model and embedding calls. Without a model key, deterministic response paths and local keyword/vector retrieval remain available; model-generated answers and semantic embeddings are limited. To use persistent Milvus hybrid retrieval, set `AGENT_VECTOR_BACKEND=milvus` in `.env` and start with `docker compose --profile vector-db up --build -d`. Milvus uses the MinIO image that the optional profile downloads. Enable reranking with `AGENT_RAG_RERANK_ENABLED=true` if the selected model provider supports it.

## Configuration

| Variable | Purpose |
| --- | --- |
| `MYSQL_DATABASE` | MySQL schema name |
| `MYSQL_PORT` | Host port for local MySQL access (defaults to `3307`) |
| `MYSQL_ROOT_PASSWORD` | Local MySQL password; replace the example value |
| `DEMO_USER_PASSWORD` | Initial password for the seeded customer accounts |
| `DEMO_ADMIN_PASSWORD` | Initial password for the seeded administrator account |
| `AGENT_OPENAI_API_KEY` | API key for the OpenAI compatible chat and embedding provider |
| `AGENT_SERVICE_AUTH_TOKEN` | Shared secret for backend-to-agent authentication |
| `AGENT_ADMIN_AUTH_TOKEN` | Separate management credential for the agent workbench; empty disables management access |
| `VITE_AGENT_BASE_URL` | Agent URL used by the workbench |
| `VITE_ECOMMERCE_BASE_URL` | Commerce API URL used by the workbench |
| `AGENT_RAG_RERANK_ENABLED` | Enable optional cross-encoder reranking |
| `AGENT_VECTOR_BACKEND` | `memory` for the default local index, or `milvus` with the optional `vector-db` profile |

## API areas

- `/api/auth` — login, logout, current identity
- `/api/products`, `/api/shop`, `/api/orders` — shopping and order lifecycle
- `/api/refund`, `/api/after-sale` — customer after-sale requests
- `/api/admin/**` — administrative product, promotion, order, user, and after-sale operations
- `/api/customer-service` — authenticated agent chat and action resume
- `/actuator/health` — service health

## Repository layout

```text
ecommerce-backend/  Spring Boot API and domain logic
ecommerce-backend/frontend/  Customer storefront and admin console
agent-service/               Python agent API, orchestration, tools, RAG, workflows, and evaluations
frontend/                    React + TypeScript agent workbench
docker-compose.yml           Local service orchestration
```

Sample customer accounts (`zhangsan`, `lisi`, `wangwu`), a sample administrator account (`admin`), and catalog/order records are initialized locally to make workflows easy to explore. Set the initial passwords in `.env`; existing account passwords are not overwritten on restart. High-risk refunds and returns pause for approval and do not move real money. The Agent API is bound to localhost for the development workbench and enforces service/admin credentials and session ownership. See [optimization and access configuration](docs/OPTIMIZATION.md) for pagination contracts, configuration and tests.

Customer-service conversations, confirmation cards and structured cross-session preferences are persisted in MySQL. See [customer-service persistence and memory](docs/CUSTOMER_SERVICE_MEMORY.md) for usage, retention and upgrade notes.
