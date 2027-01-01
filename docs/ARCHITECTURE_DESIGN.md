# 拾光商城架构设计文档

版本：V1.0｜编制日期：2026-12-23｜性质：当前实现说明与演进设计

关联文档：[需求规格说明书](./REQUIREMENTS.md)｜[短信接入说明](./SMS_LOGIN.md)

## 1. 设计目标与边界

采用“Java 业务后端 + Python 智能客服”的职责划分：Java 负责账号、权限、交易和业务事实，Python 负责意图识别、工具编排、知识检索及人工介入流程。大模型不充当业务数据库，也不能直接决定退款或获得管理员权限。

系统是面向本地实训的多服务应用，不宣称已完成生产微服务治理。商城和管理员前端共享一个 Java 服务部署，Agent 调试工作台单独运行。

## 2. 总体架构

```mermaid
flowchart TB
    U[普通用户浏览器] --> UI[React 商城]
    A[管理员浏览器] --> ADMIN[React 管理后台]
    UI --> JAVA[Spring Boot 业务 API 与客服网关]
    ADMIN --> JAVA
    JAVA --> DB[(MySQL 业务事实及短信状态)]
    JAVA --> SMS[阿里云号码认证 PNVS]
    JAVA --> AGENT[FastAPI 客服 Agent]
    WORK[React Agent 开发工作台] --> AGENT
    AGENT -->|可信服务身份调用| JAVA
    AGENT --> REDIS[(Redis 会话与工作流状态)]
    AGENT --> MODEL[兼容 OpenAI 接口的模型服务]
    AGENT --> KB[本地知识文件与默认内存检索]
    AGENT -. 可选 .-> MILVUS[(Milvus)]
    MILVUS -. 依赖 .-> MINIO[MinIO]
    MILVUS -. 依赖 .-> ETCD[etcd]
```

说明：实线表示主要调用关系，虚线表示可选向量数据库组件。商城通过 Java 客服网关访问 Agent；独立工作台直接访问 Agent 是开发路径。

## 3. 技术栈与目录职责

| 层次 | 当前技术 | 源码位置 | 职责 |
| --- | --- | --- | --- |
| 商城和后台 | React、TypeScript、Vite | `ecommerce-backend/frontend/` | 登录、商品、交易、个人主页、后台管理 |
| Java 业务服务 | Java 17 目标版本、Spring Boot 3、Spring Security、Spring Data JPA | `ecommerce-backend/src/main/java/` | 权限、业务校验、事务、API 和静态页面托管 |
| Agent 服务 | Python 3.12 容器、FastAPI、LangChain、LangGraph | `agent-service/` | 模型调用、工具、检索、对话与审批恢复 |
| 开发工作台 | React、TypeScript | `frontend/` | 对话调试、轨迹、反馈和评测 |
| 关系数据库 | MySQL 8 | Compose `mysql` | 账号、商品、订单、售后和短信状态 |
| 状态存储 | Redis | Compose `redis` | 客服结构化记忆、工作流检查点、防重复提交 |
| 检索组件 | 默认 memory，可选 Milvus + MinIO + etcd | `agent-service/rag/` | 政策和 FAQ 检索 |
| 外部短信服务 | 阿里云官方 Java SDK + PNVS API | `AliyunSmsGateway` | 发送系统生成的验证码和核验 |
| 部署与验证 | Docker Compose、Maven、前端构建、测试 | 根目录及各服务 | 本地运行与回归验证 |

版本以 `pom.xml`、`package.json`、`requirements.txt` 和 Compose 为准，本文不把依赖版本号当作性能或安全认证。

## 4. Java 业务分层

```mermaid
flowchart LR
    R[HTTP 请求] --> S[Spring Security 身份与角色校验]
    S --> C[Controller 参数及响应映射]
    C --> B[Service 归属校验与业务事务]
    B --> P[Repository 持久化]
    P --> M[(MySQL)]
    B --> E[外部适配器 Agent 或阿里云]
```

- `controller/`：对外接口，包括 Auth、Shop、Admin、CustomerService 和短信接口。
- `dto/`：请求和响应模型，不直接以持久化实体作为修改入口。
- `service/`：注册、下单、支付、资料编辑、短信挑战与管理操作。
- `repository/`：JPA 数据访问。
- `entity/`：账号、资料、交易、活动和审批实体。
- `security/`：登录主体、用户认证及 Agent 服务身份过滤器。
- `config/`：权限策略、时钟、演示初始化和 SPA 路由转发。

业务身份从登录会话或可信服务调用上下文取得。用户传入的 userId、订单号和页面内容不能独立证明数据归属。

## 5. 数据设计

### 5.1 主要实体

以下为逻辑实体及关键职责；物理表名以实体注解和 JPA 命名策略为准。

| 实体 | 关键字段或关联 | 用途 |
| --- | --- | --- |
| AppAccount | id、username、passwordHash、role、enabled、userId、verifiedMobile | 登录身份；username 和 verifiedMobile 唯一；未绑定号码可为空 |
| UserProfile | userId、nickname、mobile、memberLevel、riskLevel、avatar、avatarVersion | 用户资料和头像；mobile 是历史联系信息 |
| UserPreference / UserCoupon | userId、偏好、优惠券状态和规则 | 个性化业务资料 |
| Product | 商品标识、名称、分类、价格、库存、在售状态 | 商品主数据 |
| ProductPromotion | productId、promotionName、promotionType、价格、会员条件、起止时间、active | 商品维度的活动关联及规则 |
| CartItem | 用户、商品、数量、选中状态 | 购物车项目 |
| OrderEntity / OrderItem | 用户、订单号、状态、支付状态、金额、商品明细 | 订单与交易事实 |
| BalanceAccount / BalanceTransaction | 用户、可用余额、交易号、前后余额、订单或售后关联 | 模拟余额和资金流水 |
| LogisticsInfo / LogisticsEvent | 订单和物流轨迹 | 项目物流查询事实 |
| RefundRequest / AfterSaleRequest | 申请、订单、用户、金额或类型、处理状态 | 退款和售后申请 |
| ApprovalRequest / ApprovalRecord | 审批目标、状态、审核者和意见 | 审批请求与记录；具体使用取决于业务路径 |
| AfterSalePolicy / FaqEntry | 政策及常见问题内容 | 查询与客服知识来源 |
| SmsState | id、phone、purpose、owner、previousPhone、expiresAt、attempts、used | 短信挑战、频控计数和串行化锁记录；不保存验证码 |

### 5.2 核心逻辑关系

```mermaid
erDiagram
    APP_ACCOUNT ||--|| USER_PROFILE : userId
    APP_ACCOUNT ||--|| BALANCE_ACCOUNT : userId
    APP_ACCOUNT ||--o{ CART_ITEM : owns
    APP_ACCOUNT ||--o{ ORDER_ENTITY : places
    PRODUCT ||--o{ CART_ITEM : referenced_by
    PRODUCT ||--o{ PRODUCT_PROMOTION : participates
    ORDER_ENTITY ||--|{ ORDER_ITEM : contains
    PRODUCT ||--o{ ORDER_ITEM : referenced_by
    ORDER_ENTITY ||--o{ BALANCE_TRANSACTION : recorded_in
    ORDER_ENTITY ||--o{ AFTER_SALE_REQUEST : related_to
    ORDER_ENTITY ||--o{ REFUND_REQUEST : related_to
```

图展示逻辑关联，不代表所有连接均存在数据库外键约束。当前应用包含业务层归属校验，Hibernate 配置也限制自动外键生成。活动管理按活动名称聚合商品活动记录，并非独立的活动主表加关系表模型。

### 5.3 持久化边界

- MySQL 是订单、余额、账号、绑定号码和审批事实的权威来源。
- 头像保存到数据库二进制字段，响应提供当前用户头像地址及版本参数。
- Redis 保存有生命周期的客服和工作流状态，不作为商品或用户主数据库。
- Java 登录会话当前使用 HttpSession，未配置 Spring Session Redis；重建 Java 容器可能需要重新登录。
- 短信验证码由阿里云管理，本地 MySQL 保存挑战元信息和限流状态；该功能不依赖 Redis。

## 6. 关键时序设计

### 6.1 短信登录

```mermaid
sequenceDiagram
    participant B as 浏览器
    participant J as Java 短信接口
    participant D as MySQL
    participant A as 阿里云 PNVS
    B->>J: 发送验证码 mobile
    J->>D: 锁定 guard 校验并增加频控
    J->>A: SendSmsVerifyCode 系统生成验证码
    A-->>J: 发送受理结果
    J->>D: 保存会话和用途关联的挑战
    J-->>B: challengeId 重发间隔 有效期
    B->>J: challengeId + code
    J->>D: 检查归属 用途 过期 次数 使用状态
    J->>A: CheckSmsVerifyCode
    A-->>J: 核验结果
    alt 核验通过
        J->>D: 消费挑战 查找或创建账号及配套数据
        J->>J: 轮换 Session ID 建立登录态
        J-->>B: 当前账号
    else 核验失败
        J-->>B: 拒绝登录
    end
```

发送受理不等于手机送达。当前 `available()` 只判断开关和凭据非空，不检查阿里云权限或余额。签名错误、权限错误、额度与运营商送达问题需要分别诊断。

绑定流程复用挑战校验，但与登录使用不同 purpose 和 owner；更换号码要求新号码挑战中的旧绑定快照仍与当前账号一致，并核验原号码。资料中手填的 mobile 不参与身份认定。

`SmsLoginService` 使用 MySQL 悲观锁串行化短信操作，相关业务异常保留限流与失败次数。此方案适合低并发本地演示，但外部 API 调用期间持有全局锁会限制吞吐量。后续可改为按号码与账号锁、独立限流存储及更细粒度挑战状态机。

### 6.2 下单与余额模拟支付

```mermaid
sequenceDiagram
    participant B as 商城
    participant J as ShopService
    participant D as MySQL
    B->>J: 创建订单 商品或购物车项目
    J->>D: 查询商品 用户 库存和价格事实
    J->>D: 保存待支付订单与明细
    J-->>B: 订单号与服务端金额
    B->>J: 支付订单号
    J->>D: 校验订单归属 支付状态和余额
    J->>D: 事务内扣减余额 更新订单 写入流水
    J-->>B: 支付结果与余额
```

当前支付逻辑拒绝已支付、状态不允许和余额不足的请求。事务提供操作组合的提交边界，但生产高并发下还需检查账户锁、订单锁或条件更新、库存预占释放以及支付幂等策略，不能仅凭事务注解宣称不存在竞态。

### 6.3 客服与人工审批

1. 商城调用 `/api/customer-service/chat`，Java 网关从登录态构造可信身份与必要订单摘要。
2. Agent 读取会话快照，识别意图，调用工具获得业务事实或检索政策。
3. 确定性查询（如当前时间）使用专用路径；回答的业务事实不能由模型臆造。
4. 高风险流程进入等待人工处理状态，在 Redis 写入检查点。
5. 管理员通过授权业务接口作出决定；恢复流程读取检查点并重新检查审批与订单事实。
6. Redis 原子防重复记录和状态比较提交阻止重复恢复或冲突决定覆盖。
7. Redis 无法保存或读取高风险状态时阻断流程，不能静默换用进程内字典继续提交。

## 7. Redis 专项设计

| 存储内容 | 实现 | 生命周期与目的 |
| --- | --- | --- |
| 对话结构化快照 | `app_runtime/session_storage.py`，Hash 与 Lua | 默认空闲 TTL 1800 秒；保存最近订单等线索 |
| 会话一致性标识 | owner、generation、turn、pending_order | 防跨用户记忆使用、旧请求覆盖新状态，以及切换订单失败后误用旧订单 |
| 工作流检查点 | `app_runtime/workflow_storage.py` | 保存暂停、恢复及终态信息；默认工作流 TTL 86400 秒，可配置 |
| 防重复提交记录 | 同文件的 IdempotencyStorage 与 Lua | 同一幂等键原子登记或返回已有结果，限制重复售后动作 |

Redis 通过 Docker 数据卷持久化，启用 AOF、每秒刷盘和 noeviction。它降低进程重启造成状态丢失的风险，但不是零丢失或高可用承诺。低风险查询在存储故障时必须显式处理上下文缺失；高风险恢复必须停止。

## 8. 接口设计摘要

Java 通常使用 `success / code / message / data` 响应封装；头像接口返回图片二进制。下表不是完整 OpenAPI，详细字段以 Controller、DTO 和运行时 `/doc.html` 为准。

| 方法 | 路径 | 功能与权限 |
| --- | --- | --- |
| POST | `/api/auth/register` | 普通用户注册 |
| POST | `/api/auth/login`、`/api/auth/logout` | 密码登录、退出 |
| GET | `/api/auth/me` | 当前身份 |
| GET / POST | `/api/auth/sms/status` / `/api/auth/sms/send` | 配置可用状态、发送登录验证码 |
| POST | `/api/auth/sms/login` | 核验并登录 |
| GET / PUT | `/api/shop/profile` | 获取与修改本人资料 |
| POST / GET | `/api/shop/profile/avatar` | 上传与读取本人头像 |
| POST | `/api/shop/profile/mobile/send`、`/api/shop/profile/mobile/bind` | 绑定或更换号码的验证流程 |
| GET | `/api/shop/products?keyword=&category=`、`/api/shop/products/{productId}` | 在售商品查询及详情 |
| GET / POST / PATCH / DELETE | `/api/shop/cart` 及 `/api/shop/cart/items` 相关路径 | 购物车查询和项目维护 |
| POST / GET | `/api/shop/orders` | 创建及查询本人订单 |
| GET / POST | `/api/shop/orders/{orderNo}` / `/api/shop/orders/{orderNo}/pay` | 订单详情和模拟支付 |
| GET | `/api/shop/balance`、`/api/shop/balance/transactions` | 余额及流水 |
| POST / GET | `/api/shop/after-sales` | 售后申请及查询 |
| 多种方法 | `/api/admin/products` 及商品子路径 | ADMIN 商品维护与上下架 |
| POST | `/api/admin/promotions/unpublish?promotionName=...`、`/publish?promotionName=...` | ADMIN 下架或启用活动，第二条与第一条共用前缀 |
| GET / PATCH | `/api/admin/orders` 及订单子路径 | ADMIN 订单维护 |
| POST | `/api/admin/after-sales/{requestNo}/approve`、`reject`、`need-more-info` | ADMIN 审核售后，后两条共用前缀 |
| POST | `/api/customer-service/chat`、`/api/customer-service/resume` | USER 客服及工作流恢复 |

Agent 服务提供 `/health`、`/capabilities`、`/chat`、`/chat/resume`、`/sessions/{session_id}/trace`、`/eval/run`、`/feedback/submit` 和 `/knowledge/reload` 等接口。公开部署前需要独立审核每条接口的访问控制。

## 9. 页面组织与交互

- 密码登录：账号、密码、登录商城、手机验证码登录入口、注册入口。
- 短信登录：手机号、验证码、获取验证码、密码登录切换、验证并登录。
- 个人主页：头像区与个人信息卡片；后者包含账号、等级、昵称及绑定号码。
- 已绑定号码默认只显示当前号码和更换入口；更换表单含新旧号码验证，可取消。
- 昵称编辑与绑定操作采用同一卡片内的两个独立表单，避免嵌套 form。
- 后台独立 `/admin` 入口；客服通过侧栏呈现，页面上下文由网关复核后使用。

## 10. 部署设计

### 10.1 服务与端口

| 服务 | 容器内端口 | 标准 Compose 宿主机端口 |
| --- | --- | --- |
| Java 商城与后台 | 8081 | 8081 |
| Python Agent | 8000 | 127.0.0.1:8000 |
| MySQL | 3306 | 默认 3307，可由 MYSQL_PORT 修改 |
| Redis | 6379 | 不发布 |
| Agent 工作台 | 本地 Vite | 5173 |

容器间使用服务名通信：Java 访问 `mysql:3306` 和 `agent-service:8000`；Agent 访问 `ecommerce-service:8081` 和 `redis:6379`。宿主机端口变化不改变容器内部服务地址。

### 10.2 启动与配置更新

标准环境在根目录准备 `.env` 后使用：

```powershell
docker compose up -d --build
```

仅修改商城后端的环境变量后，可以单独重新创建该服务。若更换了共享令牌，还需同步重新创建 Agent 服务。

```powershell
docker compose up -d --no-build --no-deps ecommerce-service
```

普通 `restart` 不会重新读取 `.env`。修改源码还需要构建新镜像；`--no-build` 只适合镜像已更新或仅环境配置变化的情况。

演示初始化服务默认可能写入示例数据；维护已有活动、商品时应理解 seed 开关。不要使用删除数据卷的命令作为常规重启步骤。

### 10.3 健康与可选组件

- Java：`/actuator/health`；Agent：`/health`。
- MySQL 和 Redis 使用 Compose 健康检查。
- 默认不启用 Milvus；仅配置向量后端且启用 `vector-db` profile 时启动相关服务。
- 真实模型调用和语义向量依赖有效模型配置；配置缺失时不得把降级检索描述为完整模型能力。

## 11. 安全、异常与可观察性

### 11.1 当前机制

BCrypt 密码存储、登录会话与角色检查、订单归属检查、手机号唯一约束、短信频控、服务身份令牌，以及 Agent 检索来源和工具边界共同构成当前防护。阿里云凭据仅进入 Java 容器，前端只获得状态和挑战标识。

### 11.2 当前限制与改进项

1. `SecurityConfig` 当前关闭 CSRF，存在宽泛的默认放行以及演示建用户入口；上线前需收紧并增加针对 Cookie 会话的 CSRF 防护。
2. Java HttpSession 未共享，服务重建或多实例分发可能影响登录态；扩容前引入共享会话或明确的粘性会话方案。
3. 短信错误当前统一包装，缺少细分故障展示；应记录经过脱敏的错误码和请求标识，禁止日志记录签名请求、密钥及验证码。
4. 短信 IP 频控读取直连地址，不信任任意转发头；反向代理环境需要显式配置受信代理。
5. 检索、调试、知识重载、评测接口不能未经审核直接暴露公网。
6. 当前 JPA 使用自动更新结构；正式部署应增加版本化数据库迁移、备份恢复验证及最小权限数据库账号。
7. 全局短信锁、应用内商品列表筛选、数据库头像存储适合小规模演示；规模增加后分别评估细粒度锁、分页索引与对象存储。
8. Redis AOF、工作流幂等键及事务不等同于端到端 exactly-once；生产仍需业务幂等、重试补偿和故障恢复设计。

## 12. 验证与代码追踪

| 能力 | 主要源码 | 验证入口 |
| --- | --- | --- |
| 账号及角色 | `service/AuthService.java`、`config/SecurityConfig.java` | `EcommerceBackendApplicationTests` |
| 短信登录与绑定 | `SmsAuthController`、`SmsLoginService`、`AliyunSmsGateway` | `SmsAuthTests`、`AliyunSmsGatewayTests` |
| 个人资料与头像 | `ShopProfileController`、`ProfileEditService` | 个人资料专项回归、前端构建 |
| 商品、购物车、交易 | `ShopController`、`ShopService` | 后端业务回归 |
| 活动上下架 | `AdminPromotionController` 及相关服务 | 活动有效期与状态回归 |
| 客服网关 | `CustomerServiceGatewayService` | `CustomerServiceGatewayTests` |
| Agent 工具和检索 | `agents/`、`tools/`、`rag/` | 对话案例与 Agent 评测 |
| Redis 状态 | `app_runtime/session_storage.py`、`workflow_storage.py` | 会话与审批恢复专项测试 |

前端构建命令：`npm --prefix ecommerce-backend/frontend run build`。Java 回归命令：`mvn -f ecommerce-backend/pom.xml test`。离线构建需本机 Maven 已缓存依赖。

此前 62 项 Java 测试通过包含模拟短信服务；这不表示真实短信送达、生产性能及全套 Agent 评测均已通过。验收报告应分别记录自动化结果、手工页面结果、云服务联调结果和已知限制。
