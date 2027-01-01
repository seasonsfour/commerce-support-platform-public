# 商城付款功能 —— AI 实现提示词

> 使用方法：将本文件整体（或按"阶段"拆段）交给 AI 编码助手执行。助手必须**先阅读下方"相关文件"再动手**，按 P0 → P1 → P2 顺序逐阶段实现，每阶段结束先运行测试与构建自检，再进入下一阶段。需求依据见 [付款功能需求文档](./payment-requirements.md)，本文档与需求文档不一致时以需求文档为准。

---

## 一、任务总述

为商城（Spring Boot 3 + Java 17 + MySQL 后端，React 商城/管理端前端）新增付款功能：

1. **P0 支付闭环**：支付渠道抽象层 + 支付宝当面付（沙箱）Native 扫码支付；异步通知 + 主动查询兜底双通道确认支付结果，全程幂等；现有"模拟余额支付"保留为可选支付方式。
2. **P1 原路退款**：售后申请审批通过后自动向支付宝发起原路退款，支持部分退款，退款结果经主动查询确认，管理端可查看。
3. **P2 增强**：待支付订单超时自动关单（默认 15 分钟、释放库存、关闭渠道交易）、回调日志、管理端手动刷新支付状态、FAQ 文案修正。

要求：不破坏现有 62 项回归测试；密钥绝不入库；渠道调用可被 mock 以便测试。

## 二、项目背景与现状（事实，非推测）

- 后端位于 `ecommerce-backend/`（Maven，`com.portfolio.commerce.app` 包）。当前"支付"是 `ShopService.pay()`：从模拟余额账户（`BalanceAccount`/`BalanceTransaction`）扣款，订单 `OrderEntity.markPaid()` 置 `status=PAID_PENDING_SHIPMENT`、`paymentStatus=PAID`、`paidAt`。
- 下单后订单 `status=PENDING_PAYMENT`、`paymentStatus=UNPAID`；库存下单时原子扣减（`ProductRepository.reserveStock`），**目前没有任何库存释放路径**。
- 售后审批在 `AdminAfterSaleService.approve()`：REFUND/CANCEL_ORDER 类型把钱退回模拟余额（`creditBalance`），COMPENSATION 退余额，RETURN 不退钱。
- 商城前端为单文件应用 `ecommerce-backend/frontend/shop/src/main.tsx`（内含 `PayPage`，直接调 `api.pay`）；API 封装在 `ecommerce-backend/frontend/shared/api.ts`；管理端在 `ecommerce-backend/frontend/admin/`。
- `SecurityConfig` 中 `/api/shop/**` 需 USER 角色、`/api/admin/**` 需 ADMIN；支付宝回调端点必须新增 `permitAll`。
- 配置约定：`application.yml` 全部用 `${ENV_VAR:默认值}` 占位符（参考现有 `commerce.sms.*`）；密钥走 `.env`，`.env` 已在 `.gitignore`。
- FAQ 初始化数据（`config/DataInitializer.java`）中有文案"目前支持支付宝、微信支付和银行卡支付"，与实现不符，P2 需修正。

## 三、已确认的需求决策（不得自行更改）

1. 渠道：**支付抽象层 + 支付宝沙箱**，首期只实现支付宝当面付（渠道编码 `ALIPAY_F2F`），接口设计预留其他渠道扩展位。
2. 交互：**Native 扫码**（`alipay.trade.precreate` 预下单 → 前端展示二维码 → 轮询状态）。
3. 结果确认：**异步通知 + 主动查询兜底**，两条路径共用同一"支付成功落库"逻辑，幂等。
4. 退款：**审批通过后自动发起原路退款**，支持部分退款。
5. 余额支付：**保留为可选支付方式**，逻辑不变。
6. 环境：**支付宝沙箱**；`ALIPAY_NOTIFY_URL` 为空 = 本地查询兜底模式。
7. 超时关单：**后端定时任务**扫描，默认 15 分钟，可配置。
8. 数据模型：**新增三张表** `payment_order`、`payment_notify_log`、`payment_refund`（见第六节）。
9. 依赖：**官方 `alipay-sdk-java-v3`**（OpenAPI v3）。
10. 测试：**关键路径集成测试**，渠道以 stub/mock 隔离。

## 四、技术栈与代码约定（必须遵守）

- 后端：Spring Boot 3、Java 17、Spring Data JPA、MySQL（`ddl-auto: update`，实体自动建表）、Knife4j/springdoc 已有。
- 统一响应 `ApiResponse{success, code, message, data}`；业务错误抛 `BusinessException.badRequest/conflict/notFound`（英文错误码 + 中文提示）。
- DTO 用 Java record（参照 `dto/PaymentResponse.java`）；实体风格参照 `entity/OrderEntity.java`（无 JPA 外键约束，应用层校验归属）。
- 金额一律 `BigDecimal`（单位元，两位小数）；**调用支付宝时金额转字符串两位小数**。
- 新增配置放 `application.yml` 的 `commerce.payment.*` 段，全部 `${ENV:默认}`；同步在根目录 `.env.example` 增加空占位与注释。
- 时间统一 `LocalDateTime`；单号生成风格参照现有 `nextOrderNo()`/`nextTransactionNo()`。
- 前端：商城是单文件 `main.tsx` + `shared/api.ts`/`shared/types.ts`；管理端独立。改动沿用现有 useState/路由风格，不引入新 UI 框架。
- 安全：回调端点 `POST /api/pay/notify/alipay` 必须 `permitAll`，验签通过才处理，返回纯文本 `success`/`failure`。
- 不修改既有订单/售后状态机取值（如 `PAID_PENDING_SHIPMENT`）与既有错误码语义；只新增必要项。

## 五、相关文件（动手前先读）

- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/service/ShopService.java`（现有 pay/下单/余额逻辑）
- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/service/AdminAfterSaleService.java`（售后审批、退款到余额）
- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/entity/OrderEntity.java`、`BalanceAccount.java`、`BalanceTransaction.java`、`AfterSaleRequest.java`
- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/repository/ProductRepository.java`（`reserveStock` 参考，新增 `releaseStock`）
- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/controller/ShopController.java`、`AdminOrderController.java`、`AdminAfterSaleController.java`
- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/config/SecurityConfig.java`、`application.yml`
- `ecommerce-backend/src/main/java/com/portfolio/commerce/app/dto/PaymentResponse.java`
- `ecommerce-backend/src/test/java/com/portfolio/commerce/app/EcommerceBackendApplicationTests.java`（测试风格参考）
- 前端：`ecommerce-backend/frontend/shop/src/main.tsx`、`ecommerce-backend/frontend/shared/api.ts`、`shared/types.ts`、`ecommerce-backend/frontend/admin/adminApi.ts`
- 根目录 `.env.example`

## 六、数据模型（三张新表）

### payment_order（支付单）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK 自增 | |
| payment_no | VARCHAR(64) 唯一非空 | `PY` 前缀单号 |
| order_no | VARCHAR(64) 非空索引 | |
| user_id | VARCHAR(64) 非空 | |
| channel | VARCHAR(32) 非空 | `ALIPAY_F2F` / `BALANCE` |
| status | VARCHAR(32) 非空 | `PENDING`/`SUCCESS`/`CLOSED`/`FAILED` |
| amount | DECIMAL(10,2) 非空 | |
| refunded_amount | DECIMAL(10,2) 非空默认 0 | 累计退款金额 |
| trade_no | VARCHAR(64) 可空 | 渠道交易号 |
| qr_code | VARCHAR(2048) 可空 | 二维码内容 |
| qr_expires_at | DATETIME 可空 | |
| created_at / updated_at / paid_at | DATETIME | |

### payment_notify_log（回调日志）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK 自增 | |
| notify_id | VARCHAR(128) 唯一 | 幂等键（支付宝 `notify_id`） |
| payment_no / channel | VARCHAR | 关联信息 |
| raw_body | TEXT 非空 | 原始参数 |
| verified / handled | BOOLEAN 非空 | 验签结果 / 业务处理结果 |
| error_message | VARCHAR(512) 可空 | |
| created_at | DATETIME 非空 | |

### payment_refund（退款单）

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK 自增 | |
| refund_no | VARCHAR(64) 唯一非空 | `RF` 前缀单号 |
| order_no / payment_no / after_sale_no | VARCHAR(64) 非空 | |
| amount | DECIMAL(10,2) 非空 | |
| status | VARCHAR(32) 非空 | `PENDING`/`SUCCESS`/`FAILED` |
| out_request_no | VARCHAR(64) 唯一非空 | 渠道退款请求号（部分退款必填） |
| channel_refund_no | VARCHAR(64) 可空 | |
| reason / error_message | VARCHAR 可空 | |
| created_at / finished_at | DATETIME | |

状态机单向：支付单 `PENDING → SUCCESS|CLOSED|FAILED`；退款单 `PENDING → SUCCESS|FAILED`。终态不可回退，更新用条件更新（`where status='PENDING'`）防并发。

## 七、P0 任务清单（支付闭环）

1. **依赖**：`pom.xml` 引入 `alipay-sdk-java-v3`（官方最新版，Maven Central）。
2. **配置**：`application.yml` 增加 `commerce.payment.*` 段（`order-timeout-minutes` 默认 15、`query-interval-seconds` 默认 30、`alipay.gateway` 默认沙箱网关 `https://openapi-sandbox.dl.alipaydev.com`、`app-id`、`app-private-key`、`alipay-public-key`、`notify-url`、`enabled`）；同步 `.env.example` 占位说明。新建 `AlipayProperties` 配置绑定类。
3. **实体与仓库**：三张表实体 + Repository（参照现有实体风格）；`PaymentOrderRepository` 提供"按 order_no 查最新支付单"、"条件更新状态"方法。
4. **渠道抽象层**：定义 `PaymentChannel` 接口（方法覆盖：预下单返回二维码、查询、关闭、退款、通知验签解析），新建 `AlipayFaceToFaceChannel` 实现（构建 SDK Client、`alipay.trade.precreate`、`alipay.trade.query`、`alipay.trade.close`、`alipay.trade.refund`、`alipay.trade.fastpay.refund.query`、回调验签），`PaymentChannelRegistry` 按渠道编码注册路由。
5. **支付服务 `PaymentService`**：
   - `create(userId, orderNo, method)`：校验订单归属与状态；`BALANCE` → 委托现有 `ShopService.pay` 逻辑（返回值兼容 `PaymentResponse`）；`ALIPAY_F2F` → 幂等（已有 PENDING 支付单直接返回），否则创建支付单并调渠道预下单，返回支付单号/二维码/金额/过期时间。
   - `handlePaymentSuccess(paymentNo, tradeNo, paidAt)`：条件更新支付单 `PENDING→SUCCESS` + 回填 `trade_no` + 订单 `markPaid`，事务内完成；已被处理则直接返回成功（幂等）。
   - 查询接口方法 `status(userId, orderNo)`。
6. **回调控制器**：`POST /api/pay/notify/alipay`（`permitAll`，接收表单参数）：验签 → 落 `payment_notify_log`（`notify_id` 唯一，重复通知直接返回 `success`）→ 校验 APPID/金额 → `TRADE_SUCCESS`/`TRADE_FINISHED` 走 `handlePaymentSuccess` → 返回文本 `success`，任何失败返回 `failure`。
7. **主动查询兜底**：`@Scheduled`（间隔 `query-interval-seconds`，可配置）扫描状态 PENDING 的支付宝支付单，调 `alipay.trade.query`，已支付走 `handlePaymentSuccess`。与回调共用逻辑，避免两处状态更新不一致。
8. **查询接口**：`GET /api/shop/orders/{orderNo}/payments/status`（USER，本人订单）：返回状态、渠道、交易号、实付金额、支付时间。
9. **兼容**：保留 `POST /api/shop/orders/{orderNo}/pay` 不变（余额支付）。
10. **前端**：`shared/api.ts`/`types.ts` 增加 `createPayment`、`queryPaymentStatus`；重做 `PayPage`：支付方式选择（余额显示余额、支付宝扫码）、二维码渲染（直接使用 `qr_code` 内容）、2~3 秒轮询、成功跳转订单详情、失败/关闭提示。订单详情与列表展示支付方式与交易号。
11. **测试**：渠道以 stub 实现注入；覆盖预下单、重复预下单幂等、通知成功、重复通知幂等、验签失败拒绝、查询兜底、余额支付原逻辑。

## 八、P1 任务清单（原路退款）

1. 扩展 `AdminAfterSaleService.approve()`：售后类型 REFUND/CANCEL_ORDER 且订单支付渠道为 `ALIPAY_F2F`（存在 SUCCESS 支付单）时：
   - 校验 `0 < 退款金额 ≤ 支付单 amount − refunded_amount`，否则抛 `REFUND_AMOUNT_EXCEEDS_PAID`；
   - 创建 `payment_refund`（`out_request_no` 唯一，同一售后单防重复：`after_sale_no` 幂等校验）；
   - 调 `alipay.trade.refund`；渠道成功 → 退款单 SUCCESS、累计 `refunded_amount`；渠道失败 → 退款单 FAILED、记录 `error_message`，**审批记录与售后单仍正常完成**（不回滚审批）；
   - 审批响应中携带退款单号与退款状态，便于管理端提示。
2. COMPENSATION、RETURN 与余额支付订单的售后保持现状（退余额/不退钱）。
3. 退款结果确认：定时任务轮询 PENDING 退款单，调 `alipay.trade.fastpay.refund.query`，按结果置 SUCCESS/FAILED；处理异步通知中与退款相关的更新（若有）。
4. 管理端：`GET /api/admin/orders/{orderNo}/payments`、`GET /api/admin/orders/{orderNo}/refunds`；订单列表增加支付渠道列；售后详情展示退款单状态与失败原因。
5. 测试：全额退款、部分退款、金额超限拒绝、重复退款拒绝、渠道退款失败不回滚审批、退款查询兜底。

## 九、P2 任务清单（增强）

1. **超时关单**：`@Scheduled`（每分钟）扫描：支付单 PENDING 且 `created_at` 早于 `now − order-timeout-minutes` → 调 `alipay.trade.close`（忽略渠道侧已支付等关闭失败码，关单前先查询一次渠道状态，已支付则走 `handlePaymentSuccess` 而不关单）→ 支付单置 CLOSED → 订单 `status=CANCELED`（`paymentStatus` 保持 UNPAID）→ **释放库存**：`ProductRepository` 新增 `releaseStock(id, quantity)`（`update ... set stock = stock + :quantity`），按订单明细逐项加回。整个过程幂等（条件更新）。
2. **管理端手动刷新**：`POST /api/admin/orders/{orderNo}/payments/refresh`（ADMIN），触发一次渠道查询。
3. **回调日志完善**：所有通知（含验签失败）都落库；管理端订单详情可查看回调日志列表。
4. **FAQ 修正**：`DataInitializer` 支付方式文案改为"余额支付、支付宝扫码（沙箱）"，微信/银行卡标注为规划中。
5. **沙箱联调**：输出手动联调清单（参照需求文档 12.2 节），逐项验证后交付。

## 十、接口契约（响应结构参考）

`POST /api/shop/orders/{orderNo}/payments`，请求体 `{"method":"ALIPAY"}`：

```json
{ "success": true, "code": "OK", "message": null,
  "data": {
    "paymentNo": "PY20261227...",
    "orderNo": "SO...",
    "channel": "ALIPAY_F2F",
    "status": "PENDING",
    "amount": "88.00",
    "qrCode": "https://qr.alipay.com/...",
    "qrExpiresAt": "2026-12-27T18:47:00"
  } }
```

`method=BALANCE` 沿用现有 `PaymentResponse`（`orderNo/orderStatus/paymentStatus/paidAmount/balanceBefore/balanceAfter/transactionNo/paidAt`）。

`GET /api/shop/orders/{orderNo}/payments/status`：

```json
{ "success": true, "code": "OK", "message": null,
  "data": { "channel": "ALIPAY_F2F", "status": "SUCCESS", "amount": "88.00",
            "tradeNo": "20261227...", "paidAt": "2026-12-27T18:40:11" } }
```

回调 `POST /api/pay/notify/alipay`：表单参数（`out_trade_no`、`trade_no`、`trade_status`、`total_amount`、`app_id`、`notify_id` 等），响应纯文本 `success` 或 `failure`。

错误码示例：`PAYMENT_METHOD_UNSUPPORTED`、`ORDER_NOT_PAYABLE`、`ORDER_ALREADY_PAID`（已有）、`BALANCE_NOT_ENOUGH`（已有）、`PAYMENT_NOTIFY_VERIFY_FAILED`、`REFUND_AMOUNT_EXCEEDS_PAID`、`REFUND_DUPLICATED`。

## 十一、配置与密钥（红线）

- 真实密钥只允许存在于 `.env`（已 gitignore）或部署环境变量中；**代码、测试、文档、注释中禁止出现任何真实密钥**。
- 测试使用 stub 渠道或测试专用假密钥字符串，禁止触发真实渠道请求。
- 沙箱网关默认值 `https://openapi-sandbox.dl.alipaydev.com`；生产网关 `https://openapi.alipay.com` 仅写在注释里，代码不分支判断环境。

## 十二、每阶段完成前自检（验收标准）

- [ ] `mvn test`（或项目既有测试命令）全绿，既有 62 项回归测试不破；新增用例全部通过。
- [ ] 后端编译通过；前端 `npm run build`（商城与管理端）通过。
- [ ] 支付成功落库只处理一次（重复通知/重复查询均幂等）。
- [ ] 验签失败/金额不一致的通知被拒绝且不改变任何业务状态。
- [ ] 余额支付行为与改造前一致。
- [ ] 部分退款累计金额不超过实付金额；重复退款被拒绝。
- [ ] 超时关单后库存恢复、渠道交易关闭、重复执行无副作用。
- [ ] 密钥未入库；`git status` 无意外文件。
- [ ] OpenAPI 文档（Knife4j）能看到新接口。

## 十三、禁止事项

1. 禁止绕过或简化回调验签、金额校验与幂等处理。
2. 禁止改现有订单状态语义、破坏现有售后/余额流水行为（除 P1 明确定义的扩展点）。
3. 禁止在需求文档确认范围之外自行"顺手"新增功能（如优惠券拆单、微信支付接入）。
4. 禁止引入未确认的第三方依赖（除 `alipay-sdk-java-v3` 及其传递依赖）。
5. 禁止把 `ALIPAY_NOTIFY_URL` 强制设为某地址；留空必须能正常工作（查询兜底模式）。

## 十四、输出要求

每阶段完成后输出：① 新增/修改文件清单；② 关键实现说明（验签、幂等、状态机条件更新）；③ 测试结果摘要；④ 未完成项与风险。全部完成后输出沙箱联调操作步骤（含密钥填写位置、内网穿透配置、沙箱版支付宝 App 扫码验证步骤）。
