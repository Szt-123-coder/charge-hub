# ChargeHub：新能源汽车充电桩预约与计费系统

一个纯后端项目，模拟充电运营平台的核心业务：用户找附近的充电站、预约充电桩、扫码充电、按**分时电价**结算、用钱包支付；运营人员管理站点和桩、查看营收统计。

没有前端，接口通过 Swagger UI 调试，业务流程用 `scripts/e2e_test.py` 自动验证。

## 技术栈

| 分类 | 选型 |
| --- | --- |
| 基础框架 | Java 17、Spring Boot 3.4、Spring Security、Spring AOP |
| 数据访问 | MySQL 8、MyBatis-Plus 3.5（分页、自动填充、防全表更新） |
| 缓存与锁 | Redis 7（缓存、GEO 附近搜索、Lua 限流）、Redisson（分布式锁） |
| 消息队列 | RabbitMQ 3.13（TTL + 死信队列实现延迟消息） |
| 认证 | JWT（jjwt）、BCrypt |
| 文档与测试 | springdoc-openapi（Swagger UI）、JUnit 5、AssertJ、Python 端到端脚本 |
| 部署 | Docker Compose 启动依赖 |

## 功能

- **用户与钱包**：注册即开钱包；登录失败 5 次锁定 15 分钟；充值走“下单 → 渠道回调”流程，回调验签、核对金额、防重放、幂等入账
- **找桩**：按经纬度查附近站点（Redis GEO），显示直流 / 交流空闲桩数；站点详情含分时电价和每个桩的状态
- **预约**：预约后保留 15 分钟，超时未开始充电自动取消；每人每天最多主动取消 3 次
- **充电与计费**：开始充电 → 结束充电时按尖峰平谷电价切分时段计费，生成计费明细 → 钱包支付
- **管理端**：站点与桩管理、故障报修、每日营收、站点排行与桩利用率、峰谷电量分布、操作日志

## 项目亮点（面试时重点讲）

| 问题 | 做法 | 代码位置 |
| --- | --- | --- |
| 多人同时抢一个桩 | Redisson 锁挡住并发 + 桩状态 CAS 更新兜底，锁范围包住整个事务 | `ReservationService.reserve`、`ChargerLock`、`ChargerMapper.casStatus` |
| 一个用户只能有一个进行中的预约 / 订单 | MySQL 生成列 + 唯一索引，在数据库层强制约束 | `sql/01_schema.sql` 的 `pending_user_id`、`active_user_id` |
| 预约超时自动取消 | RabbitMQ 队列级 TTL + 死信队列；事务提交后才发消息；定时任务扫描兜底 | `RabbitConfig`、`ReservationTimeoutListener`、`ReservationCompensationJob` |
| 跨时段计费 | 按电价时段切分、按时长分摊电量、BigDecimal 计算，明细与总额严格相等 | `BillingCalculator` |
| 重复支付 / 重复回调 | 请求头幂等键（Redis SET NX）+ 订单状态条件更新 + 流水唯一索引，三层防护 | `IdempotentAspect`、`ChargeOrderService.pay`、`WalletService.handlePayCallback` |
| 余额扣成负数 | 扣款条件写在 UPDATE 的 WHERE 里，不先查后改 | `WalletMapper.deduct` |
| 缓存与数据库不一致 | Cache-Aside，事务提交后再删缓存；空值缓存防穿透；TTL 抖动防雪崩 | `StationCache` |
| 接口被刷 | Redis ZSET + Lua 滑动窗口限流 | `SlidingWindowRateLimiter` |

详细设计见 [docs/design.md](docs/design.md)，接口列表见 [docs/api.md](docs/api.md)。

## 本地运行

需要 JDK 17+、Maven 3.9+、Docker。

```bash
# 1. 启动 MySQL、Redis、RabbitMQ（首次启动会自动执行 sql/ 下的建表和初始数据脚本）
docker compose up -d

# 2. 启动服务（演示模式默认开启，会生成管理员、50 个演示用户和约 3000 条历史订单）
mvn spring-boot:run

# 3. 打开接口文档
#    http://localhost:8080/swagger-ui.html
```

演示账号：

| 角色 | 手机号 | 密码 |
| --- | --- | --- |
| 管理员 | 13800000000 | Admin@123 |
| 演示用户 | 13900000001 ~ 13900000050 | Demo@123 |

在 Swagger UI 里先调登录接口拿到 token，点右上角 Authorize 填入即可。开始充电和支付接口需要额外带请求头 `Idempotency-Key`（任意唯一字符串，如 UUID）。

### 常用环境变量

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `MYSQL_HOST` / `MYSQL_PASSWORD` | localhost / root | 数据库 |
| `REDIS_HOST` / `RABBIT_HOST` | localhost | Redis、RabbitMQ |
| `JWT_SECRET` | 演示值 | 生产环境必须修改，至少 32 字节 |
| `RESERVATION_HOLD` | 15m | 预约保留时长，测试时可设为 40s |
| `DEMO_ENABLED` | true | 演示模式：生成演示数据，允许模拟支付和模拟充电时长 |

## 测试

```bash
# 单元测试（计费、状态机、电表模拟、签名）
mvn test

# 端到端测试：需要服务正在运行，预约保留时长设为 40 秒
RESERVATION_HOLD=40s mvn spring-boot:run
pip install requests
python scripts/e2e_test.py
```

端到端脚本覆盖 10 组场景、48 项检查，包括 30 个用户并发抢同一个桩、5 个支付请求并发、清空延迟队列模拟消息丢失等。最近一次运行结果见 [docs/e2e-result.txt](docs/e2e-result.txt)。

## 目录结构

```
src/main/java/com/chargehub
├── common/        统一返回体、错误码、全局异常、traceId、单号生成
├── config/        配置属性、MyBatis-Plus、RabbitMQ、OpenAPI
├── security/      JWT、Spring Security 配置
├── infra/         分布式锁、幂等、限流、操作日志（注解 + 切面）
├── user/          注册登录
├── wallet/        钱包、充值、支付回调
├── station/       站点、充电桩、GEO 搜索、详情缓存
├── pricing/       分时电价、计费计算
├── reservation/   预约、延迟消息消费、补偿任务
├── order/         充电订单、状态机、电表模拟
└── admin/         管理端接口、统计、演示数据
sql/               建表与初始数据
scripts/           端到端测试脚本
docs/              设计文档、接口文档
```

## 说明

站点名称、地址、电价都是虚构的演示数据。真实充电桩通过 OCPP 等协议上报电表读数，本项目用“额定功率 × 时长 × 效率”模拟。
