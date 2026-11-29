package com.chargehub.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Reservation reservation, Pay pay, Demo demo) {

    /** secret 至少 32 字节（HS256 要求） */
    public record Jwt(String secret, Duration ttl) {
    }

    /**
     * @param holdTime        预约保留时长，超时未开始充电自动取消
     * @param maxCancelsPerDay 每人每天最多主动取消次数，防止恶意占桩
     */
    public record Reservation(Duration holdTime, int maxCancelsPerDay) {
    }

    /** 模拟支付渠道回调验签用的密钥 */
    public record Pay(String callbackSecret) {
    }

    /**
     * @param enabled    演示模式：允许结束充电时传入模拟时长，便于在几秒内演示跨时段计费
     * @param seedUsers  启动时生成的演示用户数
     * @param seedOrders 启动时生成的历史订单数（用于统计接口）
     */
    public record Demo(boolean enabled, int seedUsers, int seedOrders) {
    }
}
