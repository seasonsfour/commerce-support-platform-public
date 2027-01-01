# 库存、查询与 Agent 访问控制

## 库存

下单使用数据库条件更新：仅当商品在售且库存足够时扣减，并检查更新行数。
多个商品按商品 ID 顺序更新以减少锁顺序冲突；库存和订单写入处于同一事务，任一步失败全部回滚。

## 分页

- `GET /api/shop/products/page?keyword=...&category=...&page=0&size=12`
- `GET /api/shop/orders/page?status=...&page=0&size=10`
- `GET /api/shop/products/categories`：返回全部在售商品分类，不受当前页限制。

分页接口的 `data` 为 `{items, page, size, totalElements, totalPages}`。
页码从 0 开始，默认每页 20 条，size 范围 1–100；非法参数返回 400。
原 `/products`、`/orders` 接口保留数组响应格式，但也执行分页，不再全量返回。
商品按 ID 排序；订单按创建时间和 ID 倒序排序。订单页批量查询明细和商品图片。

## Agent 访问控制与配置

在根目录 `.env` 设置：

```dotenv
AGENT_SERVICE_AUTH_TOKEN=<商城与Agent共用的服务凭证>
AGENT_ADMIN_AUTH_TOKEN=<独立的工作台管理凭证>
```

两个值必须不同。管理凭证留空会关闭管理访问；服务凭证缺失或两个凭证相同会拒绝受保护请求。
更新配置后重建并启动对应服务，例如 `docker compose up --build -d ecommerce-service agent-service`。
实际服务名以所使用的 Compose 文件为准。

- 商城 Java 客服网关自动发送 `Authorization: Bearer <service token>` 和登录用户派生的 `X-Agent-User-Id`。
- 工作台在页面的“工作台管理凭证”输入框填写管理凭证。凭证只保留在页面内存，刷新后重新输入，不写入 localStorage 或前端构建产物。
- `/health` 和 `/capabilities` 仍公开；聊天、恢复和轨迹需要认证。
- `/eval/run`、`/knowledge/reload`、`/feedback/submit` 仅允许管理凭证。
- 首次聊天原子绑定会话归属；服务请求的用户标识、请求体用户和已绑定属主必须一致。恢复时会覆盖客户端自报的审核身份。
- 商城用户的恢复操作属于申请确认，不能获得管理员身份；实际业务审批仍由 Java 管理后台控制。

会话属主记录默认保存在现有 Redis 中，授权存储不可用时返回 503。
记录不独立过期，避免旧轨迹或 checkpoint 尚存时会话 ID 被其他用户重新认领。
删除属主记录时应同步清除对应轨迹、记忆和 checkpoint；启用鉴权前的旧会话需重新创建。
`AGENT_SESSION_MEMORY_BACKEND=memory` 仅适用于明确的单进程离线测试。
远程使用工作台时通过 HTTPS 访问。

## 验证

```powershell
cd ecommerce-backend
mvn test
cd ../agent-service
../.venv-agent/Scripts/python.exe -m unittest discover -s tests
```

Python 环境需先安装 `agent-service/requirements.txt`。新增测试覆盖库存并发、条件扣减回滚、分页边界、订单查询次数、Java 凭证转发、Agent 权限和会话归属。
Java 集成测试使用 H2；生产 MySQL 的并发吞吐仍需在实际部署环境压测。
