# 商城付款功能需求文档

版本：V1.0｜编制日期：2026-12-27｜适用范围：当前项目源码与本地演示版本
状态：已与项目负责人完成三轮问答确认，全部方案均经确认后写入，未确认事项一律不写入本文档。

## 1. 文档目的

本文档描述为商城新增**真实渠道付款功能**（首期接入支付宝当面付扫码支付，沙箱环境）的需求、范围、业务规则、数据模型、接口与验收标准。配套实现指引见 [付款功能实现提示词](./payment-prompt.md)。

## 2. 背景与现状（代码事实）

| 项 | 现状 |
| --- | --- |
| 现有"支付" | 仅为**模拟余额支付**：`ShopService.pay()`（`ecommerce-backend/src/main/java/com/portfolio/commerce/app/service/ShopService.java`）从模拟余额账户扣款、订单 `markPaid()`、写 `BalanceTransaction`（备注"模拟余额支付订单"），不接任何真实渠道 |
| 订单状态 | `OrderEntity`：下单后 `status=PENDING_PAYMENT`、`paymentStatus=UNPAID`；支付后 `status=PAID_PENDING_SHIPMENT`、`paymentStatus=PAID`，含 `paidAt` |
| 售后与退款 | `AdminAfterSaleService.approve()` 审批通过后把金额**退回模拟余额账户**（`creditBalance`），类型 REFUND / CANCEL_ORDER → "REFUND"，COMPENSATION → "COMPENSATION"，RETURN 不退钱 |
| 前端支付页 | 商城单页应用 `ecommerce-backend/frontend/shop`（main.tsx 中 `PayPage`）只有"确认支付"按钮，直接调 `POST /api/shop/orders/{orderNo}/pay`（`shared/api.ts` 的 `api.pay`） |
| 管理端 | 订单列表可按 `paymentStatus` 筛选；售后审批接口 `POST /api/admin/after-sales/{requestNo}/approve` 存在 |
| 缺项 | ① 无任何真实支付渠道；② 无支付单/退款单/回调日志数据表；③ **无订单取消与库存释放路径**（`ProductRepository` 只有 `reserveStock`，超时关单需新增释放库存方法）；④ FAQ 文案（`DataInitializer` 第 300 行）宣称"支持支付宝、微信支付和银行卡支付"，与代码不符 |
| 安全配置 | `SecurityConfig`：`/api/shop/**` 需 USER 角色；支付宝回调端点需新增 `permitAll` |
| 配置风格 | `application.yml` 使用 `${ENV_VAR:默认值}` 占位符（参考现有 `commerce.sms.*` 段）；密钥不得写入仓库 |

## 3. 决策记录（三轮问答，已全部确认）

| # | 决策点 | 结论 |
| --- | --- | --- |
| 1 | 支付渠道 | 支付抽象层 + 支付宝沙箱，首期落地支付宝当面付，预留微信等渠道扩展位 |
| 2 | 支付交互 | Native 扫码支付（PC 端展示二维码，支付宝 App 扫码，前端轮询状态） |
| 3 | 结果确认 | 异步通知 + 主动查询兜底，双重保障，全程幂等 |
| 4 | 退款 | 本期包含原路退款，与现有售后审批流程打通 |
| 5 | 现有余额支付 | 保留为可选支付方式之一，与新渠道在支付页并列 |
| 6 | 环境 | 官方沙箱环境；当前无沙箱账号，文档附申请指引 |
| 7 | 支付超时 | 超时自动关单，可配置，默认 15 分钟 |
| 8 | 数据模型 | 新增支付单 + 回调日志 + 退款单三张表 |
| 9 | 技术选型 | 官方 `alipay-sdk-java-v3`（OpenAPI v3，当面付 `alipay.trade.precreate`） |
| 10 | 退款触发 | 售后申请审批通过后自动向渠道发起原路退款 |
| 11 | 前端改动 | 支付页重做 + 订单详情/管理端信息展示 |
| 12 | 文档范围 | 需求分 P0/P1/P2 三阶段；提示词文档面向 AI 编码助手 |
| 13 | 本地回调 | 查询为主 + 回调可配置（本地开发可配内网穿透，部署环境用公网回调） |
| 14 | 退款额度 | 支持部分退款（售后申请金额 ≤ 订单实付金额） |
| 15 | 沙箱账号 | 暂无，两份文档均附申请指引 |
| 16 | 超时关单实现 | 后端定时任务扫描（每分钟） |
| 17 | 测试 | 关键路径集成测试，渠道调用以 mock/stub 隔离，不依赖真实沙箱 |

## 4. 范围与阶段

- **P0（支付闭环，核心）**：支付方式选择、支付渠道抽象层、支付宝预下单生成二维码、扫码支付结果确认（异步通知 + 主动查询兜底 + 幂等）、余额支付保留可用。
- **P1（原路退款）**：售后审批通过自动发起原路退款（支持部分退款）、退款结果确认、管理端展示。
- **P2（增强）**：超时自动关单（默认 15 分钟、释放库存）、回调日志与手动状态刷新、对账辅助、FAQ 文案修正、沙箱联调清单。

**非目标（本期不做）**：微信支付/银行卡真实接入（仅预留抽象层扩展位）、真实生产环境商户资质、支付渠道的对账单自动下载与自动对账任务、优惠券/组合优惠的渠道级拆单。

## 5. 总体方案

```
用户下单(PENDING_PAYMENT/UNPAID) ──> 支付页选择支付方式
        ├─ 余额支付(BALANCE) ──> 沿用现有 ShopService.pay 逻辑（不变）
        └─ 支付宝当面付(ALIPAY_F2F) ──> 后端 alipay.trade.precreate 预下单
                    │                   生成二维码 + 支付单(PENDING)
                    ├─ 用户扫码付款成功
                    ├─ 支付宝异步通知(可配置公网URL) ──验签、幂等──> 更新支付单/订单
                    └─ 后端定时主动查询(trade.query) 兜底 ──> 同上
订单 PAID ──> 售后申请 ──> 管理员审批通过 ──> alipay.trade.refund 原路退款
P2: 待支付超时(默认15分钟) ──> 定时任务关单 + 释放库存 + alipay.trade.close
```

- **渠道抽象层**：定义统一 `PaymentChannel` 接口（预下单、查询、关闭、退款、通知验签解析），首期实现 `AlipayFaceToFaceChannel`，通过渠道编码（`ALIPAY_F2F`）注册与路由，未来微信支付只需新增实现类。
- **余额支付**不改现有逻辑，仅作为支付方式之一出现在支付页。

## 6. 功能需求

优先级说明：P0 核心闭环、P1 配套能力、P2 增强。

### 6.1 支付方式选择与发起（P0）

| 编号 | 需求 | 规则与验收标准 |
| --- | --- | --- |
| PAY-01 | 支付方式选择 | 支付页展示两种方式：余额支付（显示当前余额）、支付宝扫码；余额不足时余额支付按钮禁用并提示 |
| PAY-02 | 发起支付宝支付 | 调 `POST /api/shop/orders/{orderNo}/payments`，`method=ALIPAY`；后端校验：订单属于当前用户、`status=PENDING_PAYMENT`、`paymentStatus=UNPAID`；调用渠道预下单生成二维码，返回支付单号、二维码内容、金额、过期时间 |
| PAY-03 | 预下单幂等 | 同一订单已存在 PENDING 支付单时直接返回已有二维码，不重复调用渠道；订单已支付/已关闭/超时则报错 |
| PAY-04 | 发起余额支付 | `method=BALANCE` 时沿用现有 `ShopService.pay()` 逻辑与返回结构（`PaymentResponse`），余额不足报 `BALANCE_NOT_ENOUGH`；原 `POST /api/shop/orders/{orderNo}/pay` 保留兼容 |
| PAY-05 | 二维码展示与轮询 | 前端渲染二维码（使用 `qr_code` 字段，不依赖外网图片），每 2~3 秒调状态查询接口；支付成功跳转订单详情并提示；支付单关闭/失败时提示重新下单或更换方式 |

### 6.2 支付结果确认（P0）

| 编号 | 需求 | 规则与验收标准 |
| --- | --- | --- |
| PAY-06 | 异步通知 | `POST /api/pay/notify/alipay` 接收支付宝表单通知：① RSA2 验签（支付宝公钥），验签失败拒绝并记录；② 校验商户号 APPID、金额与支付单一致；③ 以支付宝 `notify_id` 幂等去重；④ `trade_status=TRADE_SUCCESS/TRADE_FINISHED` 才置支付成功；⑤ 成功处理返回纯文本 `success`，失败返回 `failure` |
| PAY-07 | 主动查询兜底 | 定时任务（如每 30 秒）对状态 PENDING 且超过一定时间的支付单调 `alipay.trade.query`；查询到支付成功时走与回调相同的落库逻辑；本地开发（无公网回调）完全依赖此通道确认支付 |
| PAY-08 | 支付成功落库（并发安全） | 以状态机条件更新（PENDING → SUCCESS）保证只处理一次；更新支付单（渠道交易号 `trade_no`、`paid_at`）并调用订单 `markPaid()`；任何一步失败整体回滚 |
| PAY-09 | 结果查询接口 | `GET /api/shop/orders/{orderNo}/payments/status` 返回支付单状态、渠道、交易号、实付金额、支付时间；仅本人订单可查 |
| PAY-10 | 本地回调配置 | `notify_url` 可配置；本地开发默认不接回调（以查询兜底），需要验证回调时配置内网穿透地址；部署环境配置公网回调地址。文档与配置注释写清两种模式 |

### 6.3 原路退款（P1）

| 编号 | 需求 | 规则与验收标准 |
| --- | --- | --- |
| PAY-11 | 审批通过自动退款 | 扩展 `AdminAfterSaleService.approve()`：售后类型 REFUND/CANCEL_ORDER 且订单通过支付宝支付时，创建退款单并调 `alipay.trade.refund` 原路退款；COMPENSATION 与 RETURN 维持现有逻辑（退余额/不退钱） |
| PAY-12 | 部分退款 | 退款金额 = 审批通过金额（`approvedAmount`），须满足 0 < 金额 ≤ 订单实付金额 − 已累计退款金额，否则拒绝；部分退款必须传渠道唯一 `out_request_no` |
| PAY-13 | 退款结果确认 | 退款单状态 PENDING → SUCCESS/FAILED；以主动查询（`alipay.trade.fastpay.refund.query`）定时轮询 PENDING 退款单为主，异步通知为辅 |
| PAY-14 | 退款失败处理 | 渠道退款失败：退款单置 FAILED、记录错误信息，审批记录与售后单仍正常完成（审批本身不因渠道故障回滚），管理端可见失败状态并可人工介入/重试（重试入口 P2） |
| PAY-15 | 余额支付订单的售后 | 保持现状：审批通过后退回模拟余额账户，不产生退款单 |

### 6.4 管理端展示（P1）

| 编号 | 需求 | 规则与验收标准 |
| --- | --- | --- |
| PAY-16 | 订单支付信息 | `GET /api/admin/orders/{orderNo}/payments` 返回支付单列表：渠道、状态、金额、渠道交易号、二维码过期时间、创建/支付时间；管理端订单列表增加支付渠道列 |
| PAY-17 | 退款信息 | `GET /api/admin/orders/{orderNo}/refunds` 返回退款单列表：退款单号、关联售后单号、金额、状态、渠道退款号、原因、时间；管理端售后详情展示退款单状态 |

### 6.5 超时关单（P2）

| 编号 | 需求 | 规则与验收标准 |
| --- | --- | --- |
| PAY-18 | 超时自动关单 | 定时任务每分钟扫描：支付单 PENDING 且创建时间超过 `payment.order-timeout-minutes`（默认 15）→ 支付单置 CLOSED、订单 `status=CANCELED`（`paymentStatus` 保持 UNPAID）、**释放订单占用库存**（新增 `ProductRepository.releaseStock` 原子加回）、调 `alipay.trade.close` 关闭渠道交易；关单幂等 |
| PAY-19 | 超时时间配置 | `commerce.payment.order-timeout-minutes` 环境变量可配，默认 15；支付宝当面付二维码有效期 2 小时，关单后前端二维码作废提示 |

### 6.6 日志与对账辅助（P2）

| 编号 | 需求 | 规则与验收标准 |
| --- | --- | --- |
| PAY-20 | 回调日志 | 所有异步通知（无论验签成败）落 `payment_notify_log`：`notify_id` 唯一、原始参数、验签结果、处理结果、错误信息 |
| PAY-21 | 手动刷新状态 | 管理端 `POST /api/admin/orders/{orderNo}/payments/refresh` 手动触发一次渠道查询，用于处理通知丢失 |
| PAY-22 | FAQ 文案修正 | `DataInitializer` 中"支持哪些支付方式？"改为与实现一致：余额支付、支付宝扫码（沙箱）；移除或标注"微信/银行卡"为规划中 |

## 7. 数据模型（新增三张表，不改动现有订单表）

遵循现有 JPA 风格（`ddl-auto: update`，实体建表；约束以应用层校验为主）。

### 7.1 payment_order 支付单

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK 自增 | |
| payment_no | VARCHAR(64) | 唯一非空 | 支付单号，如 `PY20261227...`（沿用现有 `nextOrderNo` 式生成） |
| order_no | VARCHAR(64) | 非空，索引 | 关联 `order_header.order_no` |
| user_id | VARCHAR(64) | 非空 | 下单用户 |
| channel | VARCHAR(32) | 非空 | 渠道编码：`ALIPAY_F2F` / `BALANCE` |
| status | VARCHAR(32) | 非空 | `PENDING` / `SUCCESS` / `CLOSED` / `FAILED` |
| amount | DECIMAL(10,2) | 非空 | 支付金额（元） |
| refunded_amount | DECIMAL(10,2) | 非空，默认 0 | 累计已退款金额，部分退款校验用 |
| trade_no | VARCHAR(64) | 可空 | 渠道交易号，支付成功后回填 |
| qr_code | VARCHAR(2048) | 可空 | 预下单二维码内容 |
| qr_expires_at | DATETIME | 可空 | 二维码过期时间 |
| created_at / updated_at / paid_at | DATETIME | | |

### 7.2 payment_notify_log 渠道回调日志

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK 自增 | |
| notify_id | VARCHAR(128) | 唯一 | 支付宝 `notify_id`，幂等去重键 |
| payment_no | VARCHAR(64) | 可空 | 关联支付单 |
| channel | VARCHAR(32) | 非空 | 渠道编码 |
| raw_body | TEXT | 非空 | 原始回调参数 |
| verified | BOOLEAN | 非空 | 验签是否通过 |
| handled | BOOLEAN | 非空 | 业务是否处理成功 |
| error_message | VARCHAR(512) | 可空 | 失败原因 |
| created_at | DATETIME | 非空 | |

### 7.3 payment_refund 退款单

| 字段 | 类型 | 约束 | 说明 |
| --- | --- | --- | --- |
| id | BIGINT | PK 自增 | |
| refund_no | VARCHAR(64) | 唯一非空 | 退款单号，如 `RF...` |
| order_no / payment_no / after_sale_no | VARCHAR(64) | 非空 | 关联订单、支付单、售后单 |
| amount | DECIMAL(10,2) | 非空 | 退款金额（元） |
| status | VARCHAR(32) | 非空 | `PENDING` / `SUCCESS` / `FAILED` |
| out_request_no | VARCHAR(64) | 唯一非空 | 传给渠道的退款请求号（部分退款必填、多笔退款唯一） |
| channel_refund_no | VARCHAR(64) | 可空 | 渠道返回的退款标识 |
| reason | VARCHAR(255) | 可空 | 退款原因（售后单号与说明） |
| error_message | VARCHAR(512) | 可空 | 失败原因 |
| created_at / finished_at | DATETIME | | |

状态机（单向，应用层校验）：
- 支付单：`PENDING → SUCCESS | CLOSED | FAILED`（终态不可再变）
- 退款单：`PENDING → SUCCESS | FAILED`（终态不可再变）

## 8. 接口设计

沿用现有 `ApiResponse{success, code, message, data}` 与 `BusinessException` 错误码风格。

| 方法 | 路径 | 说明 | 权限 |
| --- | --- | --- | --- |
| POST | `/api/shop/orders/{orderNo}/payments` | 发起支付：`{"method":"BALANCE"\|"ALIPAY"}`；ALIPAY 返回支付单 + 二维码 | USER（本人订单） |
| GET | `/api/shop/orders/{orderNo}/payments/status` | 查询支付状态 | USER（本人订单） |
| POST | `/api/shop/orders/{orderNo}/pay` | 兼容保留，等价 `method=BALANCE` | USER |
| POST | `/api/pay/notify/alipay` | 支付宝异步通知（表单参数），返回文本 `success`/`failure` | **permitAll**（验签保护） |
| GET | `/api/admin/orders/{orderNo}/payments` | 支付单列表 | ADMIN |
| GET | `/api/admin/orders/{orderNo}/refunds` | 退款单列表 | ADMIN |
| POST | `/api/admin/orders/{orderNo}/payments/refresh` | 手动触发渠道状态查询（P2） | ADMIN |
| POST | `/api/admin/after-sales/{requestNo}/approve` | 现有入口，内部扩展原路退款（P1） | ADMIN |

错误码新增（示例）：`PAYMENT_METHOD_UNSUPPORTED`、`ORDER_NOT_PAYABLE`、`PAYMENT_NOTIFY_VERIFY_FAILED`、`REFUND_AMOUNT_EXCEEDS_PAID`、`REFUND_DUPLICATED`。

## 9. 配置与密钥管理

`application.yml` 新增段落（沿用占位符风格）：

```yaml
commerce:
  payment:
    order-timeout-minutes: ${PAYMENT_ORDER_TIMEOUT_MINUTES:15}
    query-interval-seconds: ${PAYMENT_QUERY_INTERVAL_SECONDS:30}
    alipay:
      gateway: ${ALIPAY_GATEWAY:https://openapi-sandbox.dl.alipaydev.com}   # 沙箱网关，生产换成 https://openapi.alipay.com
      app-id: ${ALIPAY_APP_ID:}
      app-private-key: ${ALIPAY_APP_PRIVATE_KEY:}       # 应用私钥（PEM）
      alipay-public-key: ${ALIPAY_PUBLIC_KEY:}          # 支付宝公钥（PEM，验签/验响应）
      notify-url: ${ALIPAY_NOTIFY_URL:}                 # 留空 = 本地开发模式（不接回调，靠主动查询）
      enabled: ${ALIPAY_PAYMENT_ENABLED:true}
```

规则：
1. **密钥绝不写入仓库、绝不写死在代码或文档示例中**；只通过 `.env` / 环境变量注入，`.env.example` 增加上述变量的空占位说明（`.env` 已在 `.gitignore`）。
2. 沙箱与生产的差别只有 `gateway`、`app-id` 与两把密钥，代码不分支判断环境。
3. `ALIPAY_NOTIFY_URL` 为空时：预下单不带 `notify_url`，系统以定时主动查询确认支付；本地联调需要真实回调时填入内网穿透地址（如 cpolar/ngrok 的 HTTPS 地址）。

## 10. 安全与一致性要求

1. **验签**：异步通知必须用支付宝公钥 RSA2 验签，失败一律拒绝并落日志；金额、APPID（商户号）必须与支付单一致。
2. **幂等**：`notify_id` 唯一约束 + 支付单状态机条件更新，双重防重复处理；回调重复到达返回 `success` 不重复入账。
3. **防并发**：支付成功落库用状态机条件更新（`update ... set status='SUCCESS' where status='PENDING'`），失败即放弃本次处理；退款累计金额校验在事务内完成。
4. **权限**：回调端点虽然 permitAll，但所有业务判定来自验签后的通知内容，不受登录态影响；其余端点沿用现有角色校验。
5. **金额**：内部一律 `BigDecimal`（元，两位小数）；调用渠道时转为字符串两位小数，避免浮点误差。

## 11. 前端改动

| 页面 | 改动 |
| --- | --- |
| 支付页 `PayPage`（`ecommerce-backend/frontend/shop/src/main.tsx`） | 重做：① 支付方式选择（余额 / 支付宝扫码）；② 余额支付显示当前余额并沿用原逻辑；③ 支付宝扫码展示二维码、金额、过期时间；④ 2~3 秒轮询状态，成功后跳转订单详情；⑤ 支付单关闭/失败时给出提示 |
| `shared/api.ts`、`shared/types.ts` | 新增 `createPayment`、`queryPaymentStatus`；`Payment` 类型扩展渠道/交易号字段 |
| 订单详情 / 订单列表 | 展示支付渠道、支付方式与渠道交易号 |
| 管理端（`ecommerce-backend/frontend/admin`） | 订单列表增加支付渠道列；订单详情增加支付单/退款单信息；售后详情展示退款单状态与失败原因 |

## 12. 测试策略

### 12.1 自动化集成测试（渠道以 stub/mock 隔离）

沿用现有 `EcommerceBackendApplicationTests` 风格（MockMvc + jsonPath）：

1. 下单 → 发起支付宝支付（预下单成功、返回二维码、支付单 PENDING）。
2. 重复发起支付 → 返回同一支付单，渠道预下单只调用一次。
3. 模拟异步通知（合法签名）→ 支付单 SUCCESS、订单 PAID、`trade_no` 回填。
4. 重复通知（同 `notify_id`）→ 幂等，不重复处理。
5. 验签失败/金额不一致通知 → 拒绝，不入账。
6. 主动查询兜底：渠道返回已支付 → 订单置 PAID。
7. 余额支付：正常扣款、余额不足报 `BALANCE_NOT_ENOUGH`、订单已支付不可重复支付。
8. 退款：审批通过自动发起 → 退款单 SUCCESS、金额正确；部分退款；退款金额超过已付金额被拒；重复退款被拒；渠道退款失败 → 退款单 FAILED 且审批不回滚。
9. 超时关单（P2）：PENDING 支付单超时 → 支付单 CLOSED、订单 CANCELED、库存释放。

### 12.2 手动沙箱联调清单（P2 交付前执行）

1. 按第 13 节申请沙箱账号并填入密钥，启动项目。
2. 下单 → 支付宝扫码 → 用**沙箱版支付宝 App**（正式 App 无法扫沙箱码）扫码付款。
3. 确认订单变 PAID、支付单记录渠道交易号。
4. 配置内网穿透后验证异步通知路径；关闭穿透后验证主动查询兜底。
5. 发起售后 → 管理员审批 → 沙箱内确认退款到账（沙箱钱包可见）。
6. 等待超时时间验证自动关单与库存恢复。

## 13. 支付宝沙箱申请指引（当前无沙箱账号，按此步骤申请）

1. 注册开发者账号：访问 [支付宝开放平台](https://open.alipay.com/) 注册并实名（个人账号即可使用沙箱）。
2. 进入沙箱：登录 [开放平台控制台](https://openhome.alipay.com/develop/manage) → **开发工具推荐 → 沙箱**（[沙箱环境入口](https://openhome.alipay.com/develop/sandbox/app)）。
3. 获取沙箱配置：记录**沙箱应用 APPID**；在"接口加签方式"中生成 RSA2 密钥对，上传**应用公钥**，下载保存**应用私钥**与**支付宝公钥**（注意是支付宝公钥，不是应用公钥）。
4. 沙箱买家：沙箱平台提供沙箱商家/买家测试账号与**沙箱版支付宝 App**，扫码联调必须使用它。
5. 填入本项目：把 APPID、应用私钥、支付宝公钥填入 `.env`；网关保持沙箱地址。
6. 异步通知：本地开发将 `ALIPAY_NOTIFY_URL` 留空（查询兜底模式），或配置内网穿透 HTTPS 地址。
7. 参考文档：[沙箱环境操作指引](https://ideservice.alipay.com/cms/site/0j3egl)、[统一收单线下交易预创建接口](https://opendocs.alipay.com/open-v3/fa0c2141_alipay.trade.precreate)。

> 说明：沙箱页面入口与文案可能随支付宝官方更新而变化，以沙箱页面实际展示为准。生产上线前须替换为生产网关、正式应用与正式密钥，并完成生产验收（本期不包含生产接入）。

## 14. 验收标准汇总

- **P0 验收**：支付页可选择余额/支付宝；支付宝扫码支付后（通知或查询兜底任一通道）订单正确置 PAID 且只处理一次；余额支付与既有行为一致；全部 P0 集成测试通过；无密钥泄露。
- **P1 验收**：支付宝订单售后审批通过后自动原路退款，部分退款累计不超过实付金额，退款失败可被管理端发现；P1 测试通过。
- **P2 验收**：超时订单自动关闭且库存恢复；回调日志完整；管理端可手动刷新支付状态；FAQ 文案与实现一致；沙箱真机扫码联调清单逐项通过。
- **回归**：现有订单、售后、余额流水等既有测试保持通过。
