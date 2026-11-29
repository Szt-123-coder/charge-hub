SET NAMES utf8mb4;

CREATE DATABASE IF NOT EXISTS charge_hub DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
USE charge_hub;

-- ---------------------------------------------------------------
-- 用户与钱包
-- ---------------------------------------------------------------
CREATE TABLE sys_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    phone         VARCHAR(20)  NOT NULL COMMENT '手机号，登录名',
    password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 哈希',
    nickname      VARCHAR(50)  NOT NULL,
    role          VARCHAR(20)  NOT NULL DEFAULT 'USER' COMMENT 'USER / ADMIN',
    status        TINYINT      NOT NULL DEFAULT 1 COMMENT '1 正常 0 禁用',
    created_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_phone (phone)
) ENGINE = InnoDB COMMENT '用户';

CREATE TABLE wallet (
    user_id    BIGINT        NOT NULL,
    balance    DECIMAL(12,2) NOT NULL DEFAULT 0.00,
    version    INT           NOT NULL DEFAULT 0 COMMENT '每次变动加 1，便于对账',
    updated_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id),
    CONSTRAINT ck_wallet_balance CHECK (balance >= 0)
) ENGINE = InnoDB COMMENT '钱包';

CREATE TABLE wallet_txn (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    user_id       BIGINT        NOT NULL,
    type          VARCHAR(20)   NOT NULL COMMENT 'RECHARGE / PAY',
    amount        DECIMAL(12,2) NOT NULL COMMENT '收入为正，支出为负',
    balance_after DECIMAL(12,2) NOT NULL,
    biz_no        VARCHAR(40)   NOT NULL COMMENT '业务单号：充值单号或充电订单号',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_type_biz (type, biz_no) COMMENT '同一笔业务只记一次账，兜底幂等',
    KEY idx_user_time (user_id, created_at)
) ENGINE = InnoDB COMMENT '钱包流水';

CREATE TABLE recharge_order (
    id         BIGINT        NOT NULL AUTO_INCREMENT,
    trade_no   VARCHAR(40)   NOT NULL COMMENT '充值单号，传给支付渠道',
    user_id    BIGINT        NOT NULL,
    amount     DECIMAL(12,2) NOT NULL,
    status     VARCHAR(20)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING / SUCCESS',
    channel_txn_id VARCHAR(64) NULL COMMENT '渠道流水号',
    paid_at    DATETIME      NULL,
    created_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_trade_no (trade_no),
    KEY idx_user (user_id)
) ENGINE = InnoDB COMMENT '充值单';

-- ---------------------------------------------------------------
-- 电价、站点与充电桩
-- ---------------------------------------------------------------
CREATE TABLE price_plan (
    id         BIGINT      NOT NULL AUTO_INCREMENT,
    name       VARCHAR(50) NOT NULL,
    created_at DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id)
) ENGINE = InnoDB COMMENT '电价方案';

CREATE TABLE price_period (
    id                BIGINT       NOT NULL AUTO_INCREMENT,
    plan_id           BIGINT       NOT NULL,
    period_type       VARCHAR(10)  NOT NULL COMMENT 'SHARP 尖 / PEAK 峰 / FLAT 平 / VALLEY 谷',
    start_time        TIME         NOT NULL COMMENT '含',
    end_time          TIME         NOT NULL COMMENT '不含；00:00:00 表示到当天结束',
    electricity_price DECIMAL(8,4) NOT NULL COMMENT '电费，元/kWh',
    service_price     DECIMAL(8,4) NOT NULL COMMENT '服务费，元/kWh',
    PRIMARY KEY (id),
    KEY idx_plan (plan_id, start_time)
) ENGINE = InnoDB COMMENT '分时电价时段，同一方案的时段首尾相接覆盖 24 小时';

CREATE TABLE station (
    id            BIGINT        NOT NULL AUTO_INCREMENT,
    name          VARCHAR(100)  NOT NULL,
    city          VARCHAR(30)   NOT NULL,
    address       VARCHAR(200)  NOT NULL,
    longitude     DECIMAL(10,6) NOT NULL,
    latitude      DECIMAL(10,6) NOT NULL,
    price_plan_id BIGINT        NOT NULL,
    status        TINYINT       NOT NULL DEFAULT 1 COMMENT '1 营业 0 停业',
    created_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_city (city)
) ENGINE = InnoDB COMMENT '充电站';

CREATE TABLE charger (
    id         BIGINT       NOT NULL AUTO_INCREMENT,
    station_id BIGINT       NOT NULL,
    code       VARCHAR(30)  NOT NULL COMMENT '桩编号，印在桩体上',
    type       VARCHAR(10)  NOT NULL COMMENT 'DC 直流快充 / AC 交流慢充',
    power_kw   DECIMAL(6,1) NOT NULL COMMENT '额定功率',
    status     VARCHAR(20)  NOT NULL DEFAULT 'IDLE' COMMENT 'IDLE / RESERVED / CHARGING / FAULT',
    version    INT          NOT NULL DEFAULT 0,
    created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    UNIQUE KEY uk_code (code),
    KEY idx_station_status (station_id, status)
) ENGINE = InnoDB COMMENT '充电桩';

-- ---------------------------------------------------------------
-- 预约与充电订单
-- ---------------------------------------------------------------
CREATE TABLE reservation (
    id             BIGINT      NOT NULL AUTO_INCREMENT,
    reservation_no VARCHAR(40) NOT NULL,
    user_id        BIGINT      NOT NULL,
    charger_id     BIGINT      NOT NULL,
    status         VARCHAR(20) NOT NULL COMMENT 'PENDING / USED / CANCELLED / EXPIRED',
    expire_at      DATETIME    NOT NULL COMMENT '超过这个时间还没开始充电就自动取消',
    created_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    -- 生成列 + 唯一索引：只有 PENDING 的记录有值，其余为 NULL（唯一索引允许多个 NULL），
    -- 从数据库层面保证“一个用户同时只有一个进行中的预约”
    pending_user_id BIGINT GENERATED ALWAYS AS (IF(status = 'PENDING', user_id, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_no (reservation_no),
    UNIQUE KEY uk_pending_user (pending_user_id),
    KEY idx_user_status (user_id, status),
    KEY idx_status_expire (status, expire_at) COMMENT '补偿任务扫描超时预约'
) ENGINE = InnoDB COMMENT '预约';

CREATE TABLE charge_order (
    id               BIGINT        NOT NULL AUTO_INCREMENT,
    order_no         VARCHAR(40)   NOT NULL,
    user_id          BIGINT        NOT NULL,
    station_id       BIGINT        NOT NULL,
    charger_id       BIGINT        NOT NULL,
    reservation_id   BIGINT        NULL,
    status           VARCHAR(20)   NOT NULL COMMENT 'CHARGING / PENDING_PAYMENT / PAID',
    start_time       DATETIME      NOT NULL,
    end_time         DATETIME      NULL,
    energy_kwh       DECIMAL(10,3) NULL,
    electricity_fee  DECIMAL(10,2) NULL,
    service_fee      DECIMAL(10,2) NULL,
    total_amount     DECIMAL(10,2) NULL,
    paid_at          DATETIME      NULL,
    created_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    -- 同上：一个用户同时只能有一个未完结订单；一个桩同时只能有一个充电中的订单
    active_user_id    BIGINT GENERATED ALWAYS AS (IF(status IN ('CHARGING', 'PENDING_PAYMENT'), user_id, NULL)) STORED,
    charging_charger_id BIGINT GENERATED ALWAYS AS (IF(status = 'CHARGING', charger_id, NULL)) STORED,
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_active_user (active_user_id),
    UNIQUE KEY uk_charging_charger (charging_charger_id),
    KEY idx_user_status (user_id, status),
    KEY idx_status_end (status, end_time) COMMENT '管理端按日期统计已支付订单'
) ENGINE = InnoDB COMMENT '充电订单';

CREATE TABLE order_fee_item (
    id              BIGINT        NOT NULL AUTO_INCREMENT,
    order_id        BIGINT        NOT NULL,
    period_type     VARCHAR(10)   NOT NULL,
    start_time      DATETIME      NOT NULL,
    end_time        DATETIME      NOT NULL,
    energy_kwh      DECIMAL(10,3) NOT NULL,
    electricity_price DECIMAL(8,4) NOT NULL,
    service_price   DECIMAL(8,4)  NOT NULL,
    electricity_fee DECIMAL(10,2) NOT NULL,
    service_fee     DECIMAL(10,2) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_order (order_id)
) ENGINE = InnoDB COMMENT '订单计费明细（按电价时段拆分）';

-- ---------------------------------------------------------------
-- 操作日志
-- ---------------------------------------------------------------
CREATE TABLE op_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    user_id     BIGINT       NULL,
    action      VARCHAR(50)  NOT NULL,
    target      VARCHAR(100) NULL,
    success     TINYINT      NOT NULL,
    cost_ms     INT          NOT NULL,
    error_msg   VARCHAR(255) NULL,
    created_at  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_time (created_at)
) ENGINE = InnoDB COMMENT '管理端操作日志';
