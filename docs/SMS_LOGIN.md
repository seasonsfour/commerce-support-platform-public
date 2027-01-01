# 阿里云短信验证码登录

已接入阿里云号码认证服务 PNVS。使用官方 Java SDK 调用 SendSmsVerifyCode / CheckSmsVerifyCode。
验证码由阿里云生成，只有 Model.VerifyResult=PASS 才建立登录态，不存储、不返回、不记录验证码或密钥。

## 本地配置

编辑项目根目录 `.env` 末尾的以下三项（不要把密钥发到聊天、截图或提交版本库）：

```dotenv
ALIYUN_SMS_ENABLED=true
ALIBABA_CLOUD_ACCESS_KEY_ID=填写你的AccessKey_ID
ALIBABA_CLOUD_ACCESS_KEY_SECRET=填写你的AccessKey_Secret
```

签名默认「恒创联众」。登录模板 100001，新手机号绑定模板 100004，原手机号验证模板 100005。
RAM 用户需具备 `dypns:SendSmsVerifyCode` 和 `dypns:CheckSmsVerifyCode` 权限，并保证服务已开通、额度可用。
普通 SMS 套餐不能替代短信认证服务额度。

首次启动请按照根目录 README 操作。若商城已启动，只修改了短信配置，可在项目根目录运行以下命令。

```powershell
docker compose up -d --no-build --no-deps ecommerce-service
```

不能只执行 `docker compose restart`，它不会重新注入环境变量。

## 使用

- 登录页切换「使用手机验证码登录」。新手机号验证后自动创建普通用户、用户偏好和零余额账户。
- 老用户先用密码登录，然后到「个人主页 → 登录手机号」绑定，以保留原账号和订单。
- 已绑定账号更换号码，需原手机号和新手机号都验证成功。绑定到其他账号的号码无法占用，不自动合并账户。
- 「联系手机号」仅为资料字段，与已验证的登录手机号独立。编辑资料不会改变登录凭据。
- 短信注册的新用户可持续使用短信登录，不会获得一个公开或固定的初始密码。
- 未配置服务或配置失败时，密码登录仍可用。前端 enabled 仅代表本地配置齐全，不代表阿里云权限和余额已经验证。

## 校验和频控

6 位数字验证码，5 分钟有效；每个挑战最多核验 5 次，成功后不可重用，重发使同号码同用途旧挑战失效。
挑战与浏览器会话、用途、绑定操作的账号关联；登录成功轮换 Session ID。
手机号 60 秒最多发送 1 次、滚动 24 小时 10 次；IP 每小时 20 次；应用滚动 24 小时 100 次。
发送失败也占用本地额度，避免故障期间持续调用收费接口。需要更多容量时调整 SmsLoginService 中的限额。

频控和挑战使用 MySQL 的 sms_state 表持久化，数据库锁保证并发下不会重复消费或重复创建手机号账户。
当前为本地演示商城采用全局短信操作锁，适合低并发；高并发部署应改为按号码锁和独立的限流存储。
过期记录在下一次有效发送请求时清理。请求 IP 使用直连地址，不信任客户端传入的 X-Forwarded-For；反向代理部署时须另行配置受信代理。

## 验收范围

自动化测试用模拟阿里云响应，不产生短信费用。真实发送和收码需配置有效凭据后联调。
官方说明：
- https://help.aliyun.com/zh/pnvs/developer-reference/api-dypnsapi-2017-05-25-sendsmsverifycode
- https://help.aliyun.com/zh/pnvs/developer-reference/api-dypnsapi-2017-05-25-checksmsverifycode
