package com.chargehub.order;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * 模拟电表读数。真实场景里电量由充电桩通过 OCPP 等协议定时上报，这里按“额定功率 × 时长 × 效率”估算，
 * 并以一辆车电池的可充容量为上限（充满后不再计电量）。
 */
public final class MeterSimulator {

    private static final BigDecimal EFFICIENCY = new BigDecimal("0.90");
    private static final BigDecimal BATTERY_CAP_KWH = new BigDecimal("75");

    private MeterSimulator() {
    }

    public static BigDecimal energy(BigDecimal powerKw, LocalDateTime start, LocalDateTime end) {
        BigDecimal hours = BigDecimal.valueOf(Duration.between(start, end).getSeconds())
                .divide(BigDecimal.valueOf(3600), 6, RoundingMode.HALF_UP);
        BigDecimal kwh = powerKw.multiply(hours).multiply(EFFICIENCY).setScale(3, RoundingMode.HALF_UP);
        return kwh.min(BATTERY_CAP_KWH.setScale(3, RoundingMode.HALF_UP));
    }
}
