package com.chargehub.admin;

import java.math.BigDecimal;
import java.time.LocalDate;

public final class StatsDtos {

    private StatsDtos() {
    }

    public record DailyRow(LocalDate day, Long orders, BigDecimal energyKwh, BigDecimal revenue, BigDecimal serviceRevenue) {
    }

    public record StationRow(Long stationId, String stationName, Long orders, BigDecimal energyKwh,
                             BigDecimal revenue, Long chargingSeconds, Long chargers) {
    }

    /** utilization：充电总时长 ÷（桩数 × 统计区间时长） */
    public record StationRankVO(Long stationId, String stationName, long orders, BigDecimal energyKwh,
                                BigDecimal revenue, long chargers, BigDecimal utilization) {
    }

    public record PeriodRow(String periodType, BigDecimal energyKwh, BigDecimal amount) {
    }

    public record StatusRow(String status, Long cnt) {
    }
}
