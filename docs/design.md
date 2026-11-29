# ChargeHub 设计文档

## 1. 业务流程

```
找桩 ──> 预约（保留 15 分钟）──> 开始充电 ──> 结束充电并结算 ──> 钱包支付
          │                       ▲
          ├─ 主动取消              └─ 也可以不预约，直接扫空闲的桩
          └─ 超时自动取消
```

三个核心对象的状态：

| 对象 | 状态流转 |
| --- | --- |
| 充电桩 `charger.status` | IDLE → RESERVED → CHARGING → IDLE；IDLE ↔ FAULT |
| 预约 `reservation.status` | PENDING → USED / CANCELLED / EXPIRED（后三个是终态） |
| 订单 `charge_order.status` | CHARGING → PENDING_PAYMENT → PAID |

所有状态修改都写成**带旧状态条件的 UPDATE**（`WHERE id = ? AND status = ?`），返回影响行数为 0 就说明被别的请求抢先改了。订单状态机还在代码里用枚举声明了合法流转（`OrderStatus.canTransitTo`），先校验再更新。

## 2. 表设计

| 表 | 说明 | 关键索引 |
| --- | --- | --- |
| sys_user | 用户 | `uk_phone` |
| wallet | 钱包，一人一行，`CHECK (balance >= 0)` | 主键 user_id |
| wallet_txn | 钱包流水 | `uk_type_biz (type, biz_no)` 同一笔业务只记一次账 |
| recharge_order | 充值单 | `uk_trade_no` |
| price_plan / price_period | 电价方案和时段，时段首尾相接覆盖 24 小时 | `idx_plan` |
| station | 充电站 | `idx_city` |
| charger | 充电桩 | `uk_code`、`idx_station_status` |
| reservation | 预约 | `uk_pending_user`（生成列）、`idx_status_expire` |
| charge_order | 充电订单 | `uk_active_user`、`uk_charging_charger`（生成列）、`idx_user_status`、`idx_status_end` |
| order_fee_item | 计费明细，一个订单按电价时段拆成多行 | `idx_order` |
| op_log | 管理端操作日志 | `idx_time` |

### 用生成列实现“部分唯一索引”

需求：一个用户同时只能有一个 PENDING 的预约，但可以有任意多条历史预约。PostgreSQL 有部分索引（`WHERE status = 'PENDING'`），MySQL 没有。做法是加一个生成列：

```sql
pending_user_id BIGINT GENERATED ALWAYS AS (IF(status = 'PENDING', user_id, NULL)) STORED,
UNIQUE KEY uk_pending_user (pending_user_id)
```

只有 PENDING 的行有值，其他行是 NULL，而唯一索引允许多个 NULL。订单表用同样的方法保证“一个用户只有一个未完结订单”和“一个桩只有一个充电中的订单”。

这样即使应用层的检查有漏洞（比如两个请求同时通过了“是否已有预约”的检查），数据库也会拒绝第二条插入，代码里捕获 `DuplicateKeyException` 转成业务错误。

## 3. 并发控制：多人抢同一个桩

预约和开始充电都可能有多人同时操作同一个桩。分三层：

1. **Redisson 分布式锁**（`ChargerLock`）：按桩加锁，等待 500ms 拿不到就返回“桩正在被操作”。作用是把并发请求挡在数据库之前，减少无谓的数据库竞争。
2. **状态 CAS**（`ChargerMapper.casStatus`）：`UPDATE charger SET status = 'RESERVED' WHERE id = ? AND status = 'IDLE'`。这一层保证正确性：即使锁失效（Redis 主从切换丢锁、锁过期），也不会出现两个人占同一个桩。
3. **唯一索引**：见上一节。

**锁要包住整个事务。** 代码是 `chargerLock.runLocked(id, () -> tx.execute(...))`，先加锁、再开事务、事务提交、最后释放锁。如果反过来在 `@Transactional` 方法里面加锁，方法返回时先释放锁、后提交事务，中间的空档里下一个请求拿到锁，读到的还是提交前的旧状态。所以这里用了编程式事务 `TransactionTemplate`，而不是 `@Transactional`。

端到端测试第 4 组：30 个用户同时预约同一个桩，结果只有 1 个成功，其余返回“桩不可用”或“桩正在被操作”。

## 4. 预约超时取消：延迟消息 + 补偿任务

```
预约成功（事务提交后）
  → reservation.delay.exchange → reservation.delay.queue（没有消费者，x-message-ttl = 保留时长）
  → 到期变成死信 → reservation.dlx.exchange → reservation.timeout.queue
  → ReservationTimeoutListener：如果预约还是 PENDING 且已到期，改为 EXPIRED 并释放桩
```

设计要点：

- **为什么用队列级 TTL**：消息级 TTL 只在消息到达队头时才检查是否过期，前面一条 TTL 长的消息会挡住后面 TTL 短的。这里所有预约的保留时长相同，用队列级 TTL，消息按进入顺序依次到期。如果以后要支持不同时长，可以按时长分多个队列，或者装 delayed-message 插件。
- **事务提交后再发消息**（`TransactionSynchronization.afterCommit`）：如果在事务里发，消息可能在事务提交前就被消费，查不到预约；如果事务最终回滚，又会多出一条无效消息。
- **消费幂等**：更新条件是 `status = 'PENDING' AND expire_at <= NOW() + 5s`。重复投递、用户已经开始充电、用户已经取消，这些情况都只会更新 0 行。
- **消息丢失兜底**：发送失败、消费重试 3 次仍失败、Broker 宕机都可能丢消息。`ReservationCompensationJob` 每分钟扫描“过期超过 30 秒还是 PENDING”的预约，走 `idx_status_expire` 索引。端到端测试第 10 组直接清空延迟队列模拟消息丢失，补偿任务把预约取消掉了。
- **要不要用 Outbox（本地消息表）**：Outbox 能保证“业务成功则消息一定发出”。这里因为有补偿任务兜底，消息只是让取消更及时，丢了也只是晚一点取消，所以没有引入 Outbox，少一张表和一个投递任务。

## 5. 分时电价计费

`BillingCalculator` 是一个不依赖 Spring 的纯函数，单元测试覆盖了 9 个场景。

**步骤**：

1. 校验电价方案：时段必须从 00:00 开始、首尾相接、到 24:00 结束，否则拒绝使用（防止配置错误导致某段时间没有价格）。
2. 从开始时间出发，找到所在时段，切到“时段结束”和“充电结束”中较早的那个，循环直到充电结束。可以跨多个时段、跨午夜、跨多天。相邻两段价格相同（如 23:00-24:00 和次日 00:00-08:00 都是谷）则合并。
3. 假设功率恒定，总电量按每段时长占比分摊。
4. 每段：电费 = 电量 × 电价，服务费 = 电量 × 服务费单价，各自四舍五入到分。

**金额精度**：

- 全程 `BigDecimal`，不用 `double`
- 电量保留 3 位小数；最后一段电量 = 总电量 − 前面各段之和，保证各段相加正好等于总电量，不会因为四舍五入差 0.001
- 订单总额 = 各段费用之和（而不是用总电量重新算一遍），保证明细和总额对得上

端到端测试第 6 组：模拟充电 180 分钟，切成 3 段，各段电量之和、费用之和与订单上的总数一致。

## 6. 支付：幂等与一致性

### 订单支付

```java
// ChargeOrderService.pay，简化
Boolean paid = tx.execute(status -> {
    if (orderMapper.markPaid(id) == 0) return false;          // WHERE status = 'PENDING_PAYMENT'
    walletService.payOrder(userId, orderNo, amount);          // 余额不足抛异常，整个事务回滚
    return true;
});
if (!paid && 订单在事务外重新查询不是 PAID) throw 状态错误;
```

三层防重复：

1. **接口幂等键**：请求头 `Idempotency-Key`，`IdempotentAspect` 用 Redis `SET NX` 抢占，同一个 key 只处理一次；业务失败时删除 key 允许重试。
2. **订单状态条件更新**：并发的多个支付请求只有一个能把 PENDING_PAYMENT 改成 PAID。
3. **流水唯一索引** `uk_type_biz (type, biz_no)`：最后兜底，同一个订单号不可能记两笔扣款。

**开发中遇到的一个问题**：最初的实现整个 `pay` 方法加了 `@Transactional`，`markPaid` 返回 0 后在同一个事务里重新查订单，看是不是已经被别的请求支付了。并发测试时 5 个请求有 4 个报“订单状态错误”。原因是 MySQL 默认隔离级别是**可重复读**，事务里的普通 SELECT 读的是第一次读取时建立的快照，看不到其他事务后来提交的 PAID。改成在事务外重新查询后，5 个并发请求都返回成功，钱只扣了一次。（另一种改法是用 `SELECT ... FOR UPDATE` 当前读。）

### 扣款

```sql
UPDATE wallet SET balance = balance - #{amount}, version = version + 1
WHERE user_id = #{userId} AND balance >= #{amount}
```

判断和扣减在同一条语句里，靠 InnoDB 行锁保证原子性。不用“先 SELECT 余额、Java 里比较、再 UPDATE”，那样两个请求可能同时通过判断。表上还有 `CHECK (balance >= 0)` 作为最后防线。

### 充值回调

模拟支付渠道的回调（`WalletService.handlePayCallback`）：

1. 验签：参数按 key 排序拼接，HMAC-SHA256，常量时间比较（`MessageDigest.isEqual`）
2. 时间戳超过 5 分钟视为重放
3. 核对回调金额和充值单金额
4. `UPDATE recharge_order SET status = 'SUCCESS' WHERE trade_no = ? AND status = 'PENDING'`，更新 0 行说明是重复回调，直接返回成功（渠道收不到成功响应会一直重试）
5. 加余额、记流水，和第 4 步在同一事务

## 7. 缓存

| 数据 | 方案 |
| --- | --- |
| 站点详情 `station:detail:{id}` | Cache-Aside，TTL 5 分钟 + 0~60 秒随机（防雪崩）；不存在的站点缓存 `NULL` 标记 60 秒（防穿透） |
| 附近站点 `station:geo` | Redis GEO，启动时从数据库重建；新建、停业、营业时同步更新 |
| 电价方案 | 本地缓存 `ConcurrentHashMap`，很少变化 |

**桩状态变化后什么时候删缓存**：`StationCache.evictAfterCommit` 注册在事务提交之后执行。如果在事务里删，提交前有请求读库（读到旧状态）并回填缓存，缓存就一直是旧的，直到过期。

**本地缓存的多实例问题**：改电价后其他实例的本地缓存不会失效。可以用 Redis Pub/Sub 广播失效通知，或者规定新电价从下一个整点生效。

## 8. 安全

- 密码 BCrypt；登录失败计数放 Redis，连续 5 次锁 15 分钟；手机号不存在和密码错误返回同一提示，防止探测注册情况
- JWT 无状态认证，`/api/admin/**` 限定 ADMIN 角色
- 查询订单、预约时校验归属，别人的单号返回“不存在”，不暴露单号是否有效
- 滑动窗口限流（ZSET + Lua）：登录、注册、预约、附近搜索
- MyBatis 全部用 `#{}` 参数绑定；MyBatis-Plus 的 `BlockAttackInnerInterceptor` 拦截不带 WHERE 的 UPDATE / DELETE；分页 size 上限 100
- 每个请求分配 traceId，写入日志和响应头 `X-Trace-Id`

## 9. SQL 与索引

统计接口的时间条件一律写成半开区间。下面是在约 3000 条订单的演示数据上，查询最近 7 天每日营收的 EXPLAIN 对比：

| 写法 | type | key | 预估扫描行数 |
| --- | --- | --- | --- |
| `DATE(end_time) BETWEEN ...`（对索引列用函数） | ALL | 无 | 2,910 |
| `end_time >= ? AND end_time < ?`（半开区间） | range | idx_status_end | 668 |

第二种写法实际命中 668 行，预估值与实际一致。

补偿任务的查询 `WHERE status = 'PENDING' AND expire_at < ? ORDER BY expire_at` 走 `idx_status_expire`，Extra 为 `Using index`（覆盖索引，不回表）。

## 10. 可以继续扩展的方向

- **单号生成**：现在是“时间 + 随机数”，多实例高并发下可能重复（有唯一索引兜底），可以换成雪花算法
- **分库分表**：订单量大时按 user_id 分片，管理端统计改为查预聚合的日报表
- **电表数据**：接入充电桩真实上报（OCPP），用 MQ 削峰，电量按读数差值计算
- **未支付订单催缴**：结束充电后超过一定时间未支付，限制再次充电或自动从余额扣除
- **定时任务**：多实例时只让一个实例执行补偿任务（分布式锁或 XXL-JOB）
