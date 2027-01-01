-- 拾光商城 · 数据库现场演示（只读）
-- 目标库：commerce_app（当前本地演示环境映射在 127.0.0.1:3308）
-- 用法：在 Navicat / DBeaver / DataGrip 中逐段执行；或在项目根目录执行 README 中的 PowerShell 管道命令。
-- 全部是 SELECT / SHOW，不会修改任何数据。演示时不要展示 .env 和账户敏感字段。

-- [0] 开场：确认连到哪个库、什么版本
SELECT DATABASE() AS current_database, VERSION() AS mysql_version, NOW() AS database_time;

-- [1] 全景：当前共 20 张业务表（口令：按领域分组，不逐张念）
SHOW TABLES;

-- [2] 找单：第一条就是最新订单；如果前面刚下过单，认准它的单号
SELECT order_no, status, payment_status, total_amount, created_at
FROM order_header
ORDER BY id DESC
LIMIT 5;

-- [3] 订单主从：自动取最新一笔订单，展开它的商品明细
SELECT oh.order_no, oh.status, oh.payment_status,
       oi.product_name, oi.quantity, oi.unit_price, oi.order_id
FROM order_header oh
JOIN order_item oi ON oi.order_id = oh.id
WHERE oh.id = (SELECT id FROM order_header ORDER BY id DESC LIMIT 1);

-- [4] 写证据：最新资金流水；若第 5 位刚支付成功，应能看到对应新订单的 PAYMENT 记录
SELECT transaction_no, type, order_no, amount, balance_before, balance_after, created_at
FROM balance_transaction
ORDER BY id DESC
LIMIT 3;

-- [5] 售后不是直接改结果：退款单与审批单的状态一一对应
--     预期：RF-1001 / pending_approval 对应 pending；RF-1002 / approved 对应 approved、客服主管A
SELECT rf.request_id, rf.order_no, rf.amount,
       rf.status AS refund_status,
       ar.approval_id, ar.status AS approval_status, ar.operator
FROM refund_request rf
LEFT JOIN approval_request ar ON ar.approval_id = rf.approval_id
ORDER BY rf.id;

-- [6] 兜底：不依赖现场新操作，用一笔种子订单串起
--     订单 → 明细 → 退款单 → 审批单 → 资金流水
SELECT oh.order_no, oh.status AS order_status, oh.payment_status,
       oi.product_name, oi.quantity, oi.unit_price,
       rf.request_id, rf.status AS refund_status,
       ar.status AS approval_status,
       bt.type AS ledger_type, bt.amount AS ledger_amount
FROM order_header oh
JOIN order_item oi ON oi.order_id = oh.id
LEFT JOIN refund_request rf ON rf.order_no = oh.order_no
LEFT JOIN approval_request ar ON ar.approval_id = rf.approval_id
LEFT JOIN balance_transaction bt ON bt.after_sale_no = rf.request_id
WHERE oh.order_no = 'SO20260412120000005-a1000005';
