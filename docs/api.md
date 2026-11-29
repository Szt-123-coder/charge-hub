# 接口文档

服务启动后可以在 http://localhost:8080/swagger-ui.html 在线调试，本文是概览。

## 约定

- 统一返回体：`{"code": 0, "message": "ok", "data": ..., "traceId": "..."}`，`code = 0` 表示成功，失败时 HTTP 状态码与错误类型对应（400 / 401 / 403 / 404 / 409 / 429）
- 认证：请求头 `Authorization: Bearer <token>`，token 由登录或注册接口返回
- 幂等：开始充电、支付接口需要请求头 `Idempotency-Key`（任意唯一字符串），同一个 key 只处理一次
- 时间格式 `yyyy-MM-dd HH:mm:ss`，金额单位元，电量单位 kWh

## 错误码

| 范围 | 模块 | 示例 |
| --- | --- | --- |
| 1xxxx | 通用 | 10001 参数错误、10002 未登录、10005 请求太频繁、10006 重复提交 |
| 2xxxx | 用户与钱包 | 20003 登录锁定、20004 余额不足、20005 签名校验失败 |
| 3xxxx | 站点与桩 | 30002 桩不可用、30003 桩正在被操作 |
| 4xxxx | 预约 | 40001 已有进行中的预约、40003 取消次数超限 |
| 5xxxx | 订单 | 50001 有未完结订单、50002 订单状态不允许此操作 |

## 认证

| 方法 | 路径 | 说明 | 登录 |
| --- | --- | --- | --- |
| POST | `/api/auth/login` | 登录 | 否 |
| POST | `/api/auth/register` | 注册（同时开通钱包） | 否 |
| GET | `/api/me` | 当前用户 | 是 |

## 充电站

| 方法 | 路径 | 说明 | 登录 |
| --- | --- | --- | --- |
| GET | `/api/stations/nearby` | 附近的充电站：按距离由近到远，返回各类型空闲桩数 | 否 |
| GET | `/api/stations/{id}` | 充电站详情：含分时电价和每个桩的状态 | 否 |

## 预约

| 方法 | 路径 | 说明 | 登录 |
| --- | --- | --- | --- |
| POST | `/api/reservations` | 预约充电桩：保留一段时间，超时未开始充电自动取消 | 是 |
| GET | `/api/reservations/current` | 当前进行中的预约：没有则 data 为 null | 是 |
| POST | `/api/reservations/{reservationNo}/cancel` | 取消预约 | 是 |

## 充电订单

| 方法 | 路径 | 说明 | 登录 |
| --- | --- | --- | --- |
| GET | `/api/orders` | 我的订单 | 是 |
| POST | `/api/orders/start` | 开始充电：需要请求头 Idempotency-Key | 是 |
| GET | `/api/orders/{orderNo}` | 订单详情：含按电价时段拆分的计费明细 | 是 |
| POST | `/api/orders/{orderNo}/pay` | 钱包支付：需要请求头 Idempotency-Key | 是 |
| POST | `/api/orders/{orderNo}/stop` | 结束充电并结算 | 是 |

## 钱包

| 方法 | 路径 | 说明 | 登录 |
| --- | --- | --- | --- |
| POST | `/api/pay/callback` | 支付渠道回调 | 否 |
| GET | `/api/wallet` | 查询余额 | 是 |
| POST | `/api/wallet/recharges` | 创建充值单 | 是 |
| POST | `/api/wallet/recharges/{tradeNo}/simulate-pay` | 【演示】模拟渠道支付成功：生成一个签好名的回调报文并立即处理，等同于渠道回调 | 是 |
| GET | `/api/wallet/txns` | 钱包流水 | 是 |

## 管理端

| 方法 | 路径 | 说明 | 登录 |
| --- | --- | --- | --- |
| POST | `/api/admin/chargers/{id}/fault` | 标记桩故障 | ADMIN |
| POST | `/api/admin/chargers/{id}/recover` | 故障桩恢复 | ADMIN |
| GET | `/api/admin/op-logs` | 操作日志 | ADMIN |
| GET | `/api/admin/stations` | 站点列表 | ADMIN |
| POST | `/api/admin/stations` | 新建站点（可同时建桩） | ADMIN |
| POST | `/api/admin/stations/{id}/chargers` | 给站点加桩 | ADMIN |
| POST | `/api/admin/stations/{id}/open` | 站点营业 / 停业 | ADMIN |
| GET | `/api/admin/stats/charger-status` | 桩状态汇总 | ADMIN |
| GET | `/api/admin/stats/daily` | 每日营收：按订单结束日期统计已支付订单 | ADMIN |
| GET | `/api/admin/stats/periods` | 峰谷时段电量分布 | ADMIN |
| GET | `/api/admin/stats/stations` | 站点排行：按营收排序，含桩利用率 | ADMIN |
