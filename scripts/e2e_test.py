"""
端到端验证脚本：对正在运行的服务按业务流程逐个调用接口并断言结果。

用法：
    docker compose up -d
    RESERVATION_HOLD=40s mvn spring-boot:run      # 预约保留时间调成 40 秒，方便观察超时取消
    python scripts/e2e_test.py

依赖：pip install requests
"""
import concurrent.futures as cf
import os
import random
import time
import uuid

import requests

BASE = os.environ.get("BASE_URL", "http://localhost:8080")
RABBIT_API = os.environ.get("RABBIT_API", "http://localhost:15672/api")
HOLD_SECONDS = int(os.environ.get("HOLD_SECONDS", "40"))

passed = 0


def check(cond, name, detail=""):
    global passed
    if not cond:
        raise AssertionError(f"[FAIL] {name} {detail}")
    passed += 1
    print(f"  [OK] {name}")


def call(method, path, token=None, body=None, idem=None, params=None):
    headers = {}
    if token:
        headers["Authorization"] = "Bearer " + token
    if idem:
        headers["Idempotency-Key"] = idem
    r = requests.request(method, BASE + path, json=body, headers=headers, params=params, timeout=10)
    return r.status_code, r.json()


def login(phone, password):
    code, res = call("POST", "/api/auth/login", body={"phone": phone, "password": password})
    assert code == 200, res
    return res["data"]["token"]


def demo_token(i):
    return login(f"139000{i:05d}", "Demo@123")


def idle_chargers(station_id):
    _, res = call("GET", f"/api/stations/{station_id}")
    return [c for c in res["data"]["chargers"] if c["status"] == "IDLE"]


def balance(token):
    return float(call("GET", "/api/wallet", token)[1]["data"]["balance"])


def section(title):
    print(f"\n== {title}")


# ---------------------------------------------------------------------------
section("1. 注册、登录、鉴权")
phone = "137" + str(random.randint(10_000_000, 99_999_999))
code, res = call("POST", "/api/auth/register", body={"phone": phone, "password": "Pass@123", "nickname": "测试"})
check(code == 200 and res["data"]["token"], "注册成功并返回 token")
code, res = call("POST", "/api/auth/register", body={"phone": phone, "password": "Pass@123", "nickname": "测试"})
check(res["code"] == 20001, "同一手机号重复注册被拒绝", res)
code, res = call("POST", "/api/auth/register", body={"phone": "123", "password": "1", "nickname": ""})
check(code == 400 and res["code"] == 10001, "参数校验失败返回 400", res["message"])
me_token = login(phone, "Pass@123")
code, res = call("GET", "/api/me", me_token)
check(res["data"]["phone"].count("*") == 4, "个人信息手机号脱敏", res["data"]["phone"])
code, res = call("GET", "/api/me")
check(code == 401, "未带 token 返回 401")
code, res = call("GET", "/api/admin/stats/charger-status", me_token)
check(code == 403, "普通用户访问管理端返回 403")
for _ in range(5):
    call("POST", "/api/auth/login", body={"phone": phone, "password": "wrong"})
code, res = call("POST", "/api/auth/login", body={"phone": phone, "password": "Pass@123"})
check(res["code"] == 20003, "连续输错 5 次密码后锁定，正确密码也不能登录", res["message"])

# ---------------------------------------------------------------------------
section("2. 附近站点（Redis GEO）和站点详情缓存")
code, res = call("GET", "/api/stations/nearby", params={"lng": 120.21, "lat": 30.21, "radiusKm": 10})
names = [s["name"] for s in res["data"]]
check(code == 200 and names[0] == "滨江科技园充电站", "离滨江最近的是滨江科技园站", names)
dists = [s["distanceKm"] for s in res["data"]]
check(dists == sorted(dists), "结果按距离升序", dists)
check(all(s["dcTotal"] == 2 and s["acTotal"] == 4 for s in res["data"]), "每站 2 个直流、4 个交流")
code, res = call("GET", "/api/stations/nearby", params={"lng": 108.89, "lat": 34.21, "radiusKm": 3})
check(res["data"] and all(s["distanceKm"] <= 3 for s in res["data"]), "半径 3 公里内的西安站点",
      [(s["name"], s["distanceKm"]) for s in res["data"]])
code, res = call("GET", "/api/stations/1")
check(len(res["data"]["prices"]) == 8, "站点详情包含 8 个电价时段")
code, res = call("GET", "/api/stations/9999")
code2, res2 = call("GET", "/api/stations/9999")
check(code == 404 and code2 == 404, "不存在的站点返回 404（第二次命中空值缓存）")

# ---------------------------------------------------------------------------
section("3. 充值与支付回调（验签、幂等、防篡改）")
user = demo_token(1)
before = balance(user)
code, res = call("POST", "/api/wallet/recharges", user, {"amount": 200})
trade_no = res["data"]["tradeNo"]
code, res = call("POST", f"/api/wallet/recharges/{trade_no}/simulate-pay", user)
callback = res["data"]
check(abs(balance(user) - before - 200) < 1e-6, "模拟渠道回调后余额 +200")
code, res = call("POST", "/api/pay/callback", body=callback)
check(code == 200 and abs(balance(user) - before - 200) < 1e-6, "同一回调再来一次：返回成功但不重复加钱")
fake = dict(callback, amount="99999.00")
code, res = call("POST", "/api/pay/callback", body=fake)
check(res["code"] == 20005, "篡改金额后签名校验失败", res["message"])
old = dict(callback, timestamp=str(int(time.time()) - 3600))
code, res = call("POST", "/api/pay/callback", body=old)
check(res["code"] == 20005, "一小时前的回调被当作重放拒绝")

# ---------------------------------------------------------------------------
section("4. 预约：并发抢同一个桩")
target = idle_chargers(2)[0]["id"]
racers = random.sample(range(10, 50), 30)
tokens = [demo_token(i) for i in racers]
with cf.ThreadPoolExecutor(30) as pool:
    results = list(pool.map(lambda t: call("POST", "/api/reservations", t, {"chargerId": target}), tokens))
winners = [i for i, (c, r) in enumerate(results) if c == 200]
codes = sorted({r["code"] for c, r in results if c != 200})
check(len(winners) == 1, f"30 个用户同时预约同一个桩，只有 1 个成功", f"winners={len(winners)}")
check(set(codes) <= {30002, 30003}, "其余请求返回“桩不可用”或“桩正在被操作”", codes)
winner = tokens[winners[0]]
rno = results[winners[0]][1]["data"]["reservationNo"]
code, res = call("POST", "/api/reservations", winner, {"chargerId": idle_chargers(2)[0]["id"]})
check(res["code"] == 40001, "同一用户不能同时有两个预约")
code, res = call("POST", f"/api/reservations/{rno}/cancel", tokens[(winners[0] + 1) % 30])
check(code == 404, "不能取消别人的预约")
code, res = call("POST", f"/api/reservations/{rno}/cancel", winner)
check(code == 200, "取消自己的预约")
st = {c["id"]: c["status"] for c in call("GET", "/api/stations/2")[1]["data"]["chargers"]}
check(st[target] == "IDLE", "取消后桩恢复空闲（缓存已在事务提交后失效）")

# ---------------------------------------------------------------------------
section("5. 预约超时自动取消（RabbitMQ TTL + 死信队列）")
u5 = demo_token(2)
c5 = idle_chargers(3)[0]["id"]
code, res = call("POST", "/api/reservations", u5, {"chargerId": c5})
rno5 = res["data"]["reservationNo"]
print(f"  等待 {HOLD_SECONDS + 8} 秒让预约过期…")
time.sleep(HOLD_SECONDS + 8)
code, res = call("GET", "/api/reservations/current", u5)
check(res["data"] is None, "超时后不再有进行中的预约")
st = {c["id"]: c["status"] for c in call("GET", "/api/stations/3")[1]["data"]["chargers"]}
check(st[c5] == "IDLE", "超时后桩自动释放")

# ---------------------------------------------------------------------------
section("6. 充电、计费、支付")
u6 = demo_token(3)
c6 = idle_chargers(4)[0]["id"]
call("POST", "/api/reservations", u6, {"chargerId": c6})
key = str(uuid.uuid4())
code, res = call("POST", "/api/orders/start", u6, {"chargerId": c6}, idem=key)
order_no = res["data"]["orderNo"]
check(code == 200 and res["data"]["status"] == "CHARGING", "用预约过的桩开始充电")
code, res = call("POST", "/api/orders/start", u6, {"chargerId": c6}, idem=key)
check(res["code"] == 10006, "同一个 Idempotency-Key 重复提交被拦截")
code, res = call("POST", "/api/orders/start", u6, {"chargerId": c6})
check(code == 400, "不带 Idempotency-Key 被拒绝")
code, res = call("POST", "/api/orders/start", u6, {"chargerId": idle_chargers(4)[0]["id"]}, idem=str(uuid.uuid4()))
check(res["code"] == 50001, "有进行中的订单时不能再开一单")
code, res = call("POST", f"/api/orders/{order_no}/pay", u6, idem=str(uuid.uuid4()))
check(res["code"] == 50002, "充电中的订单不能支付（状态机校验）")
code, res = call("POST", f"/api/orders/{order_no}/stop", u6, {"simulatedMinutes": 180})
order = res["data"]
items = order["feeItems"]
check(order["status"] == "PENDING_PAYMENT", "结束充电后进入待支付")
kwh_sum = round(sum(float(i["energyKwh"]) for i in items), 3)
fee_sum = round(sum(float(i["electricityFee"]) + float(i["serviceFee"]) for i in items), 2)
check(kwh_sum == float(order["energyKwh"]) and fee_sum == float(order["totalAmount"]),
      f"计费明细 {len(items)} 段，电量和金额与订单总数一致", f"{kwh_sum} kWh / {fee_sum} 元")
bal_before = balance(u6)
with cf.ThreadPoolExecutor(5) as pool:
    pays = list(pool.map(lambda _: call("POST", f"/api/orders/{order_no}/pay", u6, idem=str(uuid.uuid4())), range(5)))
check(all(c == 200 for c, _ in pays), "5 个支付请求并发，都返回成功")
check(abs(bal_before - balance(u6) - float(order["totalAmount"])) < 1e-6, "但只扣了一次钱", order["totalAmount"])
_, txns = call("GET", "/api/wallet/txns", u6)
check(sum(1 for t in txns["data"]["records"] if t["bizNo"] == order_no) == 1, "钱包流水只有一条")

# ---------------------------------------------------------------------------
section("7. 余额不足")
p2 = "136" + str(random.randint(10_000_000, 99_999_999))
_, res = call("POST", "/api/auth/register", body={"phone": p2, "password": "Pass@123", "nickname": "没钱"})
poor = res["data"]["token"]
c7 = idle_chargers(5)[0]["id"]
_, res = call("POST", "/api/orders/start", poor, {"chargerId": c7}, idem=str(uuid.uuid4()))
o7 = res["data"]["orderNo"]
call("POST", f"/api/orders/{o7}/stop", poor, {"simulatedMinutes": 30})
code, res = call("POST", f"/api/orders/{o7}/pay", poor, idem=str(uuid.uuid4()))
check(res["code"] == 20004, "余额为 0 时支付失败")
_, res = call("GET", f"/api/orders/{o7}", poor)
check(res["data"]["status"] == "PENDING_PAYMENT", "支付失败后订单仍是待支付（事务回滚）")

# ---------------------------------------------------------------------------
section("8. 每天最多取消 3 次预约")
p8 = "135" + str(random.randint(10_000_000, 99_999_999))
u8 = call("POST", "/api/auth/register", body={"phone": p8, "password": "Pass@123", "nickname": "取消测试"})[1]["data"]["token"]
for n in range(4):
    c8 = idle_chargers(6)[0]["id"]
    code, res = call("POST", "/api/reservations", u8, {"chargerId": c8})
    if res["code"] != 0:
        break
    code, res = call("POST", f"/api/reservations/{res['data']['reservationNo']}/cancel", u8)
check(res["code"] == 40003, "第 4 次取消被拒绝", res["message"])

# ---------------------------------------------------------------------------
section("9. 管理端")
admin = login("13800000000", "Admin@123")
today = time.strftime("%Y-%m-%d")
month_ago = time.strftime("%Y-%m-%d", time.localtime(time.time() - 30 * 86400))
_, res = call("GET", "/api/admin/stats/daily", admin, params={"from": month_ago, "to": today})
check(len(res["data"]) >= 28, "每日营收有近 30 天的数据", len(res["data"]))
_, res = call("GET", "/api/admin/stats/stations", admin, params={"from": month_ago, "to": today, "limit": 3})
check(len(res["data"]) == 3 and 0 < float(res["data"][0]["utilization"]) < 1, "站点排行含利用率",
      [(s["stationName"], s["revenue"], s["utilization"]) for s in res["data"]])
_, res = call("GET", "/api/admin/stats/periods", admin, params={"from": month_ago, "to": today})
check({r["periodType"] for r in res["data"]} == {"SHARP", "PEAK", "FLAT", "VALLEY"}, "峰谷时段电量分布")
_, res = call("GET", "/api/admin/stats/daily", admin, params={"from": "2026-01-01", "to": today})
check(res["code"] == 10001, "统计区间超过 92 天被拒绝")
fault_id = idle_chargers(7)[0]["id"]
code, _ = call("POST", f"/api/admin/chargers/{fault_id}/fault", admin)
st = {c["id"]: c["status"] for c in call("GET", "/api/stations/7")[1]["data"]["chargers"]}
check(code == 200 and st[fault_id] == "FAULT", "标记故障后用户侧立刻看到")
code, res = call("POST", "/api/reservations", demo_token(5), {"chargerId": fault_id})
check(res["code"] == 30002, "故障桩不能预约")
call("POST", f"/api/admin/chargers/{fault_id}/recover", admin)
_, res = call("GET", "/api/admin/op-logs", admin)
check(res["data"]["records"][0]["action"] == "故障恢复", "操作日志记录了管理员操作")

# ---------------------------------------------------------------------------
section("10. 消息丢失时由补偿任务兜底")
u10 = demo_token(6)
c10 = idle_chargers(8)[0]["id"]
_, res = call("POST", "/api/reservations", u10, {"chargerId": c10})
time.sleep(1)
r = requests.delete(f"{RABBIT_API}/queues/%2F/reservation.delay.queue/contents", auth=("guest", "guest"), timeout=5)
check(r.status_code == 204, "清空延迟队列，模拟消息丢失")
deadline = time.time() + HOLD_SECONDS + 120
while time.time() < deadline:
    if call("GET", "/api/reservations/current", u10)[1]["data"] is None:
        break
    time.sleep(5)
check(call("GET", "/api/reservations/current", u10)[1]["data"] is None, "补偿任务扫描到超时预约并取消")
st = {c["id"]: c["status"] for c in call("GET", "/api/stations/8")[1]["data"]["chargers"]}
check(st[c10] == "IDLE", "桩被释放")

print(f"\n全部通过，共 {passed} 项检查")
